package com.shoppinglist.household;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.shoppinglist.common.BadRequestException;
import com.shoppinglist.common.ForbiddenException;
import com.shoppinglist.common.GoneException;
import com.shoppinglist.common.NotFoundException;
import com.shoppinglist.household.Membership.Role;
import com.shoppinglist.user.AppUser;
import com.shoppinglist.user.AppUserRepository;

@Service
@Transactional
public class HouseholdService {

	static final Duration INVITE_TTL = Duration.ofDays(7);

	private static final SecureRandom RANDOM = new SecureRandom();

	private final HouseholdRepository households;

	private final MembershipRepository memberships;

	private final InviteRepository invites;

	private final AppUserRepository users;

	private final ApplicationEventPublisher events;

	public HouseholdService(HouseholdRepository households, MembershipRepository memberships,
			InviteRepository invites, AppUserRepository users, ApplicationEventPublisher events) {
		this.households = households;
		this.memberships = memberships;
		this.invites = invites;
		this.users = users;
		this.events = events;
	}

	@Transactional(readOnly = true)
	public List<HouseholdSummary> listForUser(UUID userId) {
		return households.findSummariesForUser(userId);
	}

	public HouseholdDetail create(UUID userId, String name) {
		Household household = households.save(new Household(name.trim(), userId));
		memberships.save(new Membership(household.getId(), userId, Role.OWNER));
		return detail(household, Role.OWNER);
	}

	@Transactional(readOnly = true)
	public HouseholdDetail get(UUID userId, UUID householdId) {
		Membership membership = requireMembership(userId, householdId);
		return detail(households.getReferenceById(householdId), membership.getRole());
	}

	/** Any member may invite; the token is single-use and expires after {@link #INVITE_TTL}. */
	public Invite createInvite(UUID userId, UUID householdId) {
		requireMembership(userId, householdId);
		return invites.save(new Invite(newToken(), householdId, userId, Instant.now().plus(INVITE_TTL)));
	}

	@Transactional(readOnly = true)
	public InvitePreview previewInvite(UUID userId, String token) {
		Invite invite = invites.findById(token).orElseThrow(() -> new NotFoundException("Invite not found"));
		boolean alreadyMember = isMember(userId, invite.getHouseholdId());
		if (!alreadyMember) {
			ensureRedeemable(invite);
		}
		Household household = households.getReferenceById(invite.getHouseholdId());
		String invitedBy = users.findById(invite.getCreatedBy()).map(AppUser::getDisplayName).orElse("Someone");
		return new InvitePreview(household.getId(), household.getName(), invitedBy, invite.getExpiresAt(),
				alreadyMember);
	}

	/** Idempotent for existing members: they are not re-added and the token is not consumed. */
	public HouseholdDetail acceptInvite(UUID userId, String token) {
		Invite invite = invites.findForUpdate(token).orElseThrow(() -> new NotFoundException("Invite not found"));
		UUID householdId = invite.getHouseholdId();
		if (!isMember(userId, householdId)) {
			ensureRedeemable(invite);
			invite.markUsed(userId, Instant.now());
			memberships.save(new Membership(householdId, userId, Role.MEMBER));
		}
		return get(userId, householdId);
	}

	/**
	 * Leaving as owner hands ownership to the longest-standing member; the last member
	 * leaving deletes the household.
	 */
	public void leave(UUID userId, UUID householdId) {
		Membership membership = requireMembership(userId, householdId);
		memberships.delete(membership);
		events.publishEvent(new MembershipEnded(householdId, userId));

		List<Membership> remaining = memberships.findByHouseholdOrderByJoinedAt(householdId);
		if (remaining.isEmpty()) {
			households.deleteById(householdId);
		}
		else if (membership.isOwner() && remaining.stream().noneMatch(Membership::isOwner)) {
			remaining.getFirst().promoteToOwner();
		}
	}

	public void removeMember(UUID userId, UUID householdId, UUID memberId) {
		Membership membership = requireMembership(userId, householdId);
		if (!membership.isOwner()) {
			throw new ForbiddenException("Only the owner can remove members");
		}
		if (memberId.equals(userId)) {
			throw new BadRequestException("Use leave to remove yourself");
		}
		Membership target = memberships.findById(new Membership.Id(householdId, memberId))
				.orElseThrow(() -> new NotFoundException("Member not found"));
		memberships.delete(target);
		events.publishEvent(new MembershipEnded(householdId, memberId));
	}

	/** Guard for other modules (lists, items) whose data belongs to a household. */
	@Transactional(readOnly = true)
	public void requireMember(UUID userId, UUID householdId) {
		requireMembership(userId, householdId);
	}

	/** Non-members get 404 rather than 403 so household ids can't be probed. */
	private Membership requireMembership(UUID userId, UUID householdId) {
		return memberships.findById(new Membership.Id(householdId, userId))
				.orElseThrow(() -> new NotFoundException("Household not found"));
	}

	@Transactional(readOnly = true)
	public boolean isMember(UUID userId, UUID householdId) {
		return memberships.existsById(new Membership.Id(householdId, userId));
	}

	private static void ensureRedeemable(Invite invite) {
		if (invite.isUsed()) {
			throw new GoneException("This invite has already been used");
		}
		if (invite.isExpired(Instant.now())) {
			throw new GoneException("This invite has expired");
		}
	}

	private HouseholdDetail detail(Household household, Role myRole) {
		return new HouseholdDetail(household.getId(), household.getName(), myRole, household.getCreatedAt(),
				memberships.findMemberViews(household.getId()));
	}

	private static String newToken() {
		byte[] bytes = new byte[32];
		RANDOM.nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

}
