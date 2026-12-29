package com.shoppinglist.household;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import com.shoppinglist.TestcontainersBase;
import com.shoppinglist.common.ForbiddenException;
import com.shoppinglist.common.GoneException;
import com.shoppinglist.household.Membership.Role;
import com.shoppinglist.list.ListService;
import com.shoppinglist.user.AppUser;
import com.shoppinglist.user.AppUserRepository;

/**
 * {@link HouseholdService} against PostgreSQL. Not {@code @Transactional}: every service call commits on its own,
 * as in production, so the assertions read committed rows. Each test creates its own users and household.
 */
@SpringBootTest
class HouseholdServiceIntegrationTest extends TestcontainersBase {

	@Autowired
	HouseholdService service;

	@Autowired
	ListService listService;

	@Autowired
	HouseholdRepository households;

	@Autowired
	MembershipRepository memberships;

	@Autowired
	InviteRepository invites;

	@Autowired
	AppUserRepository users;

	@Autowired
	JdbcTemplate jdbc;

	final UUID alice = UUID.randomUUID();

	final UUID bob = UUID.randomUUID();

	final UUID carol = UUID.randomUUID();

	@Test
	void create_shouldPersistHouseholdAndOwnerMembership() {
		user(alice, "Alice");

		HouseholdDetail detail = service.create(alice, "  Home ");

		assertThat(households.findById(detail.id())).get().extracting(Household::getName).isEqualTo("Home");
		assertThat(memberships.findById(new Membership.Id(detail.id(), alice)))
				.get().extracting(Membership::getRole).isEqualTo(Role.OWNER);
		assertThat(detail.members()).extracting(MemberView::displayName).containsExactly("Alice");
	}

	@Test
	void create_shouldRollBackEverything_whenNameExceedsColumn() {
		user(alice, "Alice");

		assertThatThrownBy(() -> service.create(alice, "x".repeat(101))).isInstanceOf(DataAccessException.class);

		assertThat(service.listForUser(alice)).isEmpty();
		assertThat(count("select count(*) from membership where user_id = ?", alice)).isZero();
	}

	@Test
	void create_shouldFail_whenUserIsNotKnownLocally() {
		assertThatThrownBy(() -> service.create(UUID.randomUUID(), "Home")).isInstanceOf(DataAccessException.class);
	}

	@Test
	void listForUser_shouldReturnOwnHouseholdsSortedCaseInsensitivelyWithMemberCounts() {
		user(alice, "Alice");
		user(bob, "Bob");
		UUID beta = service.create(alice, "beta").id();
		service.create(alice, "Alpha");
		service.create(bob, "Not mine");
		join(bob, beta, alice);

		assertThat(service.listForUser(alice))
				.extracting(HouseholdSummary::name, HouseholdSummary::myRole, HouseholdSummary::memberCount)
				.containsExactly(tuple("Alpha", Role.OWNER, 1L), tuple("beta", Role.OWNER, 2L));
		assertThat(service.listForUser(bob)).extracting(HouseholdSummary::myRole)
				.containsExactlyInAnyOrder(Role.OWNER, Role.MEMBER);
	}

	@Test
	void acceptInvite_shouldPersistMembershipAndConsumeToken() {
		user(alice, "Alice");
		user(bob, "Bob");
		UUID home = service.create(alice, "Home").id();
		Invite invite = service.createInvite(alice, home);

		HouseholdDetail detail = service.acceptInvite(bob, invite.getToken());

		assertThat(detail.members()).extracting(MemberView::displayName).containsExactly("Alice", "Bob");
		assertThat(memberships.existsById(new Membership.Id(home, bob))).isTrue();
		assertThat(invites.findById(invite.getToken()).orElseThrow().isUsedBy(bob)).isTrue();
	}

	@Test
	void acceptInvite_shouldRejectSecondRedeemerAndKeepFirst() {
		user(alice, "Alice");
		user(bob, "Bob");
		user(carol, "Carol");
		UUID home = service.create(alice, "Home").id();
		String token = service.createInvite(alice, home).getToken();
		service.acceptInvite(bob, token);

		assertThatThrownBy(() -> service.acceptInvite(carol, token)).isInstanceOf(GoneException.class);

		assertThat(memberships.existsById(new Membership.Id(home, carol))).isFalse();
		assertThat(invites.findById(token).orElseThrow().isUsedBy(bob)).isTrue();
		// Idempotent for the member who already redeemed it.
		assertThat(service.acceptInvite(bob, token).myRole()).isEqualTo(Role.MEMBER);
	}

	/** The row lock in {@link InviteRepository#findForUpdate} is what makes this hold. */
	@Test
	void acceptInvite_shouldLetExactlyOneOfTwoConcurrentRedeemersIn() throws Exception {
		user(alice, "Alice");
		user(bob, "Bob");
		user(carol, "Carol");
		UUID home = service.create(alice, "Home").id();
		String token = service.createInvite(alice, home).getToken();

		List<Object> outcomes = runConcurrently(() -> service.acceptInvite(bob, token),
				() -> service.acceptInvite(carol, token));

		assertThat(outcomes).filteredOn(GoneException.class::isInstance).hasSize(1);
		assertThat(outcomes).filteredOn(HouseholdDetail.class::isInstance).hasSize(1);
		assertThat(count("select count(*) from membership where household_id = ?", home)).isEqualTo(2);
	}

	@Test
	void acceptInvite_shouldRejectExpiredInvite() {
		user(alice, "Alice");
		user(bob, "Bob");
		UUID home = service.create(alice, "Home").id();
		String token = "expired-" + UUID.randomUUID();
		invites.save(new Invite(token, home, alice, Instant.now().minusSeconds(60)));

		assertThatThrownBy(() -> service.acceptInvite(bob, token))
				.isInstanceOf(GoneException.class)
				.hasMessageContaining("expired");
		assertThat(memberships.existsById(new Membership.Id(home, bob))).isFalse();
	}

	@Test
	void previewInvite_shouldShowInviterName() {
		user(alice, "Alice");
		user(bob, "Bob");
		UUID home = service.create(alice, "Home").id();
		Invite invite = service.createInvite(alice, home);

		InvitePreview preview = service.previewInvite(bob, invite.getToken());

		assertThat(preview.householdName()).isEqualTo("Home");
		assertThat(preview.invitedBy()).isEqualTo("Alice");
		assertThat(preview.alreadyMember()).isFalse();
	}

	@Test
	void leave_shouldPromoteLongestStandingMember_whenOwnerLeaves() {
		user(alice, "Alice");
		user(bob, "Bob");
		user(carol, "Carol");
		UUID home = service.create(alice, "Home").id();
		join(bob, home, alice);
		join(carol, home, alice);

		service.leave(alice, home);

		assertThat(memberships.existsById(new Membership.Id(home, alice))).isFalse();
		assertThat(memberships.findById(new Membership.Id(home, bob))).get()
				.extracting(Membership::getRole).isEqualTo(Role.OWNER);
		assertThat(memberships.findById(new Membership.Id(home, carol))).get()
				.extracting(Membership::getRole).isEqualTo(Role.MEMBER);
	}

	@Test
	void leave_shouldDeleteHouseholdAndCascadeToInvitesAndLists_whenLastMemberLeaves() {
		user(alice, "Alice");
		UUID home = service.create(alice, "Home").id();
		service.createInvite(alice, home);
		listService.saveList(alice, home, UUID.randomUUID(), "Groceries");

		service.leave(alice, home);

		assertThat(households.existsById(home)).isFalse();
		assertThat(count("select count(*) from invite where household_id = ?", home)).isZero();
		assertThat(count("select count(*) from shopping_list where household_id = ?", home)).isZero();
	}

	@Test
	void removeMember_shouldDeleteMembership_whenOwnerRemovesSomeone() {
		user(alice, "Alice");
		user(bob, "Bob");
		UUID home = service.create(alice, "Home").id();
		join(bob, home, alice);

		service.removeMember(alice, home, bob);

		assertThat(memberships.existsById(new Membership.Id(home, bob))).isFalse();
		assertThat(service.isMember(bob, home)).isFalse();
	}

	@Test
	void removeMember_shouldLeaveDatabaseUnchanged_whenMemberTriesIt() {
		user(alice, "Alice");
		user(bob, "Bob");
		UUID home = service.create(alice, "Home").id();
		join(bob, home, alice);

		assertThatThrownBy(() -> service.removeMember(bob, home, alice)).isInstanceOf(ForbiddenException.class);

		assertThat(memberships.existsById(new Membership.Id(home, alice))).isTrue();
		assertThat(memberships.existsById(new Membership.Id(home, bob))).isTrue();
	}

	private void user(UUID id, String name) {
		users.save(new AppUser(id, name, null));
	}

	private void join(UUID userId, UUID householdId, UUID inviter) {
		service.acceptInvite(userId, service.createInvite(inviter, householdId).getToken());
	}

	private long count(String sql, UUID id) {
		return jdbc.queryForObject(sql, Long.class, id);
	}

	/** Starts every task at the same moment; returns each result, or the exception it threw. */
	private static List<Object> runConcurrently(Callable<?>... tasks) throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(tasks.length);
		try {
			CountDownLatch start = new CountDownLatch(1);
			List<Future<?>> futures = new ArrayList<>();
			for (Callable<?> task : tasks) {
				futures.add(pool.submit(() -> {
					start.await();
					return task.call();
				}));
			}
			start.countDown();
			List<Object> outcomes = new ArrayList<>();
			for (Future<?> future : futures) {
				try {
					outcomes.add(future.get(30, TimeUnit.SECONDS));
				}
				catch (ExecutionException ex) {
					outcomes.add(ex.getCause());
				}
			}
			return outcomes;
		}
		finally {
			pool.shutdownNow();
		}
	}

}
