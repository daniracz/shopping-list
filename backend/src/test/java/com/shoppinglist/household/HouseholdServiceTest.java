package com.shoppinglist.household;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import com.shoppinglist.common.BadRequestException;
import com.shoppinglist.common.ForbiddenException;
import com.shoppinglist.common.GoneException;
import com.shoppinglist.common.NotFoundException;
import com.shoppinglist.household.Membership.Role;
import com.shoppinglist.user.AppUser;
import com.shoppinglist.user.AppUserRepository;

@ExtendWith(MockitoExtension.class)
class HouseholdServiceTest {

	static final UUID ALICE = UUID.randomUUID();

	static final UUID BOB = UUID.randomUUID();

	static final UUID CAROL = UUID.randomUUID();

	@Mock
	HouseholdRepository households;

	@Mock
	MembershipRepository memberships;

	@Mock
	InviteRepository invites;

	@Mock
	AppUserRepository users;

	@Mock
	ApplicationEventPublisher events;

	@InjectMocks
	HouseholdService service;

	final Household home = new Household("Home", ALICE);

	// --- create / get / list

	@Test
	void create_shouldTrimNameAndMakeCreatorTheOwner() {
		when(households.save(any(Household.class))).thenAnswer(call -> call.getArgument(0));
		List<MemberView> members = List.of(new MemberView(ALICE, "Alice", Role.OWNER, Instant.now()));
		when(memberships.findMemberViews(any())).thenReturn(members);

		HouseholdDetail result = service.create(ALICE, "  Home  ");

		assertThat(result.name()).isEqualTo("Home");
		assertThat(result.myRole()).isEqualTo(Role.OWNER);
		assertThat(result.members()).isEqualTo(members);
		ArgumentCaptor<Membership> membership = ArgumentCaptor.forClass(Membership.class);
		verify(memberships).save(membership.capture());
		assertThat(membership.getValue().getHouseholdId()).isEqualTo(result.id());
		assertThat(membership.getValue().getUserId()).isEqualTo(ALICE);
		assertThat(membership.getValue().isOwner()).isTrue();
	}

	@Test
	void get_shouldReturnDetailWithCallersRole_whenMember() {
		memberOfHome(BOB, Role.MEMBER);
		when(households.getReferenceById(home.getId())).thenReturn(home);

		HouseholdDetail result = service.get(BOB, home.getId());

		assertThat(result.id()).isEqualTo(home.getId());
		assertThat(result.name()).isEqualTo("Home");
		assertThat(result.myRole()).isEqualTo(Role.MEMBER);
	}

	@Test
	void get_shouldThrowNotFound_whenNotMember() {
		assertThatThrownBy(() -> service.get(CAROL, home.getId()))
				.isInstanceOf(NotFoundException.class)
				.hasMessageContaining("Household not found");
		verifyNoInteractions(households);
	}

	@Test
	void listForUser_shouldReturnRepositorySummaries() {
		List<HouseholdSummary> summaries = List.of(new HouseholdSummary(home.getId(), "Home", Role.OWNER, 2));
		when(households.findSummariesForUser(ALICE)).thenReturn(summaries);

		assertThat(service.listForUser(ALICE)).isEqualTo(summaries);
	}

	// --- invites

	@Test
	void createInvite_shouldIssueRandomUrlSafeTokenExpiringInSevenDays() {
		memberOfHome(BOB, Role.MEMBER);
		when(invites.save(any(Invite.class))).thenAnswer(call -> call.getArgument(0));

		Invite first = service.createInvite(BOB, home.getId());
		Invite second = service.createInvite(BOB, home.getId());

		assertThat(first.getToken()).matches("[A-Za-z0-9_-]{43}");
		assertThat(first.getToken()).isNotEqualTo(second.getToken());
		assertThat(first.getHouseholdId()).isEqualTo(home.getId());
		assertThat(first.getCreatedBy()).isEqualTo(BOB);
		assertThat(first.getExpiresAt())
				.isCloseTo(Instant.now().plus(HouseholdService.INVITE_TTL), within(5, ChronoUnit.SECONDS));
		assertThat(first.isUsed()).isFalse();
	}

	@Test
	void createInvite_shouldThrowNotFound_whenNotMember() {
		assertThatThrownBy(() -> service.createInvite(CAROL, home.getId())).isInstanceOf(NotFoundException.class);
		verifyNoInteractions(invites);
	}

	@Test
	void previewInvite_shouldShowHouseholdAndInviter() {
		Invite invite = openInvite();
		when(invites.findById(invite.getToken())).thenReturn(Optional.of(invite));
		when(households.getReferenceById(home.getId())).thenReturn(home);
		when(users.findById(ALICE)).thenReturn(Optional.of(new AppUser(ALICE, "Alice", null)));

		InvitePreview preview = service.previewInvite(CAROL, invite.getToken());

		assertThat(preview).isEqualTo(
				new InvitePreview(home.getId(), "Home", "Alice", invite.getExpiresAt(), false));
	}

	@Test
	void previewInvite_shouldFallBackToSomeone_whenInviterIsUnknown() {
		Invite invite = openInvite();
		when(invites.findById(invite.getToken())).thenReturn(Optional.of(invite));
		when(households.getReferenceById(home.getId())).thenReturn(home);

		assertThat(service.previewInvite(CAROL, invite.getToken()).invitedBy()).isEqualTo("Someone");
	}

	@Test
	void previewInvite_shouldThrowNotFound_whenTokenIsUnknown() {
		assertThatThrownBy(() -> service.previewInvite(CAROL, "nope"))
				.isInstanceOf(NotFoundException.class)
				.hasMessageContaining("Invite not found");
	}

	@Test
	void previewInvite_shouldThrowGone_whenUsedOrExpired() {
		Invite used = openInvite();
		used.markUsed(BOB, Instant.now());
		Invite expired = new Invite("expired", home.getId(), ALICE, Instant.now().minusSeconds(1));
		when(invites.findById(used.getToken())).thenReturn(Optional.of(used));
		when(invites.findById("expired")).thenReturn(Optional.of(expired));

		assertThatThrownBy(() -> service.previewInvite(CAROL, used.getToken()))
				.isInstanceOf(GoneException.class)
				.hasMessageContaining("already been used");
		assertThatThrownBy(() -> service.previewInvite(CAROL, "expired"))
				.isInstanceOf(GoneException.class)
				.hasMessageContaining("expired");
	}

	@Test
	void previewInvite_shouldNotFail_whenCallerIsAlreadyMemberOfUsedInvite() {
		Invite used = openInvite();
		used.markUsed(BOB, Instant.now());
		when(invites.findById(used.getToken())).thenReturn(Optional.of(used));
		when(memberships.existsById(new Membership.Id(home.getId(), BOB))).thenReturn(true);
		when(households.getReferenceById(home.getId())).thenReturn(home);

		assertThat(service.previewInvite(BOB, used.getToken()).alreadyMember()).isTrue();
	}

	@Test
	void acceptInvite_shouldAddMemberAndConsumeToken() {
		Invite invite = openInvite();
		when(invites.findForUpdate(invite.getToken())).thenReturn(Optional.of(invite));
		memberOfHome(CAROL, Role.MEMBER); // visible once accepted
		when(households.getReferenceById(home.getId())).thenReturn(home);

		HouseholdDetail result = service.acceptInvite(CAROL, invite.getToken());

		assertThat(result.myRole()).isEqualTo(Role.MEMBER);
		assertThat(invite.isUsedBy(CAROL)).isTrue();
		ArgumentCaptor<Membership> membership = ArgumentCaptor.forClass(Membership.class);
		verify(memberships).save(membership.capture());
		assertThat(membership.getValue().getUserId()).isEqualTo(CAROL);
		assertThat(membership.getValue().getRole()).isEqualTo(Role.MEMBER);
	}

	@Test
	void acceptInvite_shouldBeIdempotentForExistingMembers() {
		Invite invite = openInvite();
		when(invites.findForUpdate(invite.getToken())).thenReturn(Optional.of(invite));
		when(memberships.existsById(new Membership.Id(home.getId(), BOB))).thenReturn(true);
		memberOfHome(BOB, Role.MEMBER);
		when(households.getReferenceById(home.getId())).thenReturn(home);

		service.acceptInvite(BOB, invite.getToken());

		assertThat(invite.isUsed()).isFalse();
		verify(memberships, never()).save(any());
	}

	@Test
	void acceptInvite_shouldThrowGoneAndAddNobody_whenAlreadyUsed() {
		Invite invite = openInvite();
		invite.markUsed(BOB, Instant.now());
		when(invites.findForUpdate(invite.getToken())).thenReturn(Optional.of(invite));

		assertThatThrownBy(() -> service.acceptInvite(CAROL, invite.getToken())).isInstanceOf(GoneException.class);
		verify(memberships, never()).save(any());
	}

	@Test
	void acceptInvite_shouldThrowGone_whenExpiresExactlyNow() {
		Invite invite = new Invite("t", home.getId(), ALICE, Instant.now());
		when(invites.findForUpdate("t")).thenReturn(Optional.of(invite));

		assertThatThrownBy(() -> service.acceptInvite(CAROL, "t")).isInstanceOf(GoneException.class);
		assertThat(invite.isUsed()).isFalse();
	}

	@Test
	void acceptInvite_shouldThrowNotFound_whenTokenIsUnknown() {
		assertThatThrownBy(() -> service.acceptInvite(CAROL, "nope")).isInstanceOf(NotFoundException.class);
	}

	// --- leave / remove

	@Test
	void leave_shouldHandOwnershipToLongestStandingMember_whenOwnerLeaves() {
		Membership owner = memberOfHome(ALICE, Role.OWNER);
		Membership bob = new Membership(home.getId(), BOB, Role.MEMBER);
		Membership carol = new Membership(home.getId(), CAROL, Role.MEMBER);
		when(memberships.findByHouseholdOrderByJoinedAt(home.getId())).thenReturn(List.of(bob, carol));

		service.leave(ALICE, home.getId());

		verify(memberships).delete(owner);
		verify(events).publishEvent(new MembershipEnded(home.getId(), ALICE));
		assertThat(bob.isOwner()).isTrue();
		assertThat(carol.isOwner()).isFalse();
		verify(households, never()).deleteById(any());
	}

	@Test
	void leave_shouldKeepRoles_whenMemberLeaves() {
		memberOfHome(BOB, Role.MEMBER);
		Membership owner = new Membership(home.getId(), ALICE, Role.OWNER);
		Membership carol = new Membership(home.getId(), CAROL, Role.MEMBER);
		when(memberships.findByHouseholdOrderByJoinedAt(home.getId())).thenReturn(List.of(owner, carol));

		service.leave(BOB, home.getId());

		assertThat(carol.isOwner()).isFalse();
		verify(households, never()).deleteById(any());
	}

	@Test
	void leave_shouldDeleteHousehold_whenLastMemberLeaves() {
		memberOfHome(ALICE, Role.OWNER);
		when(memberships.findByHouseholdOrderByJoinedAt(home.getId())).thenReturn(List.of());

		service.leave(ALICE, home.getId());

		verify(households).deleteById(home.getId());
		verify(events).publishEvent(new MembershipEnded(home.getId(), ALICE));
	}

	@Test
	void leave_shouldThrowNotFound_whenNotMember() {
		assertThatThrownBy(() -> service.leave(CAROL, home.getId())).isInstanceOf(NotFoundException.class);
		verify(memberships, never()).delete(any());
		verifyNoInteractions(events);
	}

	@Test
	void removeMember_shouldDeleteMembershipAndPublishEvent_whenOwner() {
		memberOfHome(ALICE, Role.OWNER);
		Membership bob = memberOfHome(BOB, Role.MEMBER);

		service.removeMember(ALICE, home.getId(), BOB);

		verify(memberships).delete(bob);
		verify(events).publishEvent(new MembershipEnded(home.getId(), BOB));
	}

	@Test
	void removeMember_shouldThrowForbidden_whenCallerIsNotOwner() {
		memberOfHome(BOB, Role.MEMBER);

		assertThatThrownBy(() -> service.removeMember(BOB, home.getId(), ALICE))
				.isInstanceOf(ForbiddenException.class);
		verify(memberships, never()).delete(any());
	}

	@Test
	void removeMember_shouldThrowBadRequest_whenOwnerRemovesThemselves() {
		memberOfHome(ALICE, Role.OWNER);

		assertThatThrownBy(() -> service.removeMember(ALICE, home.getId(), ALICE))
				.isInstanceOf(BadRequestException.class)
				.hasMessageContaining("leave");
	}

	@Test
	void removeMember_shouldThrowNotFound_whenTargetIsNotMember() {
		memberOfHome(ALICE, Role.OWNER);

		assertThatThrownBy(() -> service.removeMember(ALICE, home.getId(), CAROL))
				.isInstanceOf(NotFoundException.class)
				.hasMessageContaining("Member not found");
		verifyNoInteractions(events);
	}

	// --- guards

	@Test
	void requireMember_shouldPassForMembersAndThrowForOthers() {
		memberOfHome(BOB, Role.MEMBER);

		service.requireMember(BOB, home.getId());
		assertThatThrownBy(() -> service.requireMember(CAROL, home.getId())).isInstanceOf(NotFoundException.class);
	}

	@Test
	void isMember_shouldReflectRepository() {
		when(memberships.existsById(new Membership.Id(home.getId(), BOB))).thenReturn(true);

		assertThat(service.isMember(BOB, home.getId())).isTrue();
		assertThat(service.isMember(CAROL, home.getId())).isFalse();
	}

	private Membership memberOfHome(UUID userId, Role role) {
		Membership membership = new Membership(home.getId(), userId, role);
		when(memberships.findById(new Membership.Id(home.getId(), userId))).thenReturn(Optional.of(membership));
		return membership;
	}

	private Invite openInvite() {
		return new Invite("token-" + UUID.randomUUID(), home.getId(), ALICE, Instant.now().plusSeconds(3600));
	}

}
