package com.shoppinglist.household;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase.Replace;
import org.springframework.dao.DataIntegrityViolationException;

import com.shoppinglist.TestcontainersBase;
import com.shoppinglist.household.Membership.Role;
import com.shoppinglist.user.AppUser;
import com.shoppinglist.user.AppUserRepository;

/** Household, membership and invite queries and constraints against PostgreSQL; each test is rolled back. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = Replace.NONE)
class MembershipRepositoryIntegrationTest extends TestcontainersBase {

	@Autowired
	MembershipRepository memberships;

	@Autowired
	HouseholdRepository households;

	@Autowired
	InviteRepository invites;

	@Autowired
	AppUserRepository users;

	UUID alice;

	UUID bob;

	@BeforeEach
	void users() {
		alice = users.saveAndFlush(new AppUser(UUID.randomUUID(), "Alice", null)).getId();
		bob = users.saveAndFlush(new AppUser(UUID.randomUUID(), "Bob", null)).getId();
	}

	@Test
	void findMemberViews_shouldJoinUserNamesInJoinOrder() {
		UUID home = household("Home", alice);
		join(home, bob, Role.MEMBER);

		assertThat(memberships.findMemberViews(home))
				.extracting(MemberView::userId, MemberView::displayName, MemberView::role)
				.containsExactly(tuple(alice, "Alice", Role.OWNER), tuple(bob, "Bob", Role.MEMBER));
		assertThat(memberships.findByHouseholdOrderByJoinedAt(home)).extracting(Membership::getUserId)
				.containsExactly(alice, bob);
	}

	@Test
	void findSummariesForUser_shouldSortByNameIgnoringCaseAndCountMembers() {
		UUID zoo = household("zoo", alice);
		household("Attic", alice);
		household("Bob's", bob);
		join(zoo, bob, Role.MEMBER);

		assertThat(households.findSummariesForUser(alice))
				.extracting(HouseholdSummary::name, HouseholdSummary::myRole, HouseholdSummary::memberCount)
				.containsExactly(tuple("Attic", Role.OWNER, 1L), tuple("zoo", Role.OWNER, 2L));
	}

	@Test
	void findForUpdate_shouldFindInviteByToken() {
		UUID home = household("Home", alice);
		invites.saveAndFlush(new Invite("tok-" + home, home, alice, Instant.now().plusSeconds(60)));

		assertThat(invites.findForUpdate("tok-" + home)).get().extracting(Invite::getHouseholdId).isEqualTo(home);
		assertThat(invites.findForUpdate("missing")).isEmpty();
	}

	@Test
	void membership_shouldRequireExistingUser() {
		UUID home = household("Home", alice);

		assertThatThrownBy(() -> join(home, UUID.randomUUID(), Role.MEMBER))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	private UUID household(String name, UUID owner) {
		UUID id = households.saveAndFlush(new Household(name, owner)).getId();
		join(id, owner, Role.OWNER);
		return id;
	}

	private void join(UUID householdId, UUID userId, Role role) {
		memberships.saveAndFlush(new Membership(householdId, userId, role));
	}

}
