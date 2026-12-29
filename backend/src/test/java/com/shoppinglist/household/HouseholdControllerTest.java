package com.shoppinglist.household;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.jwt.Jwt;

import com.shoppinglist.household.HouseholdController.CreateHouseholdRequest;
import com.shoppinglist.household.HouseholdController.InviteResponse;
import com.shoppinglist.household.Membership.Role;
import com.shoppinglist.user.AppUser;
import com.shoppinglist.user.CurrentUserService;

/** {@link HouseholdController} and {@link InviteController}: caller resolution and response mapping. */
@ExtendWith(MockitoExtension.class)
class HouseholdControllerTest {

	static final UUID ALICE = UUID.randomUUID();

	final Jwt jwt = Jwt.withTokenValue("t").header("alg", "none").subject(ALICE.toString()).build();

	final UUID householdId = UUID.randomUUID();

	final HouseholdDetail detail = new HouseholdDetail(householdId, "Home", Role.OWNER, Instant.now(), List.of());

	@Mock
	HouseholdService householdService;

	@Mock
	CurrentUserService currentUserService;

	HouseholdController households;

	InviteController inviteController;

	@BeforeEach
	void controllers() {
		when(currentUserService.syncFromToken(jwt)).thenReturn(new AppUser(ALICE, "Alice", null));
		households = new HouseholdController(householdService, currentUserService);
		inviteController = new InviteController(householdService, currentUserService);
	}

	@Test
	void create_shouldAnswerCreatedWithLocation() {
		when(householdService.create(ALICE, "Home")).thenReturn(detail);

		ResponseEntity<HouseholdDetail> response = households.create(jwt, new CreateHouseholdRequest("Home"));

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		assertThat(response.getHeaders().getLocation()).hasToString("/api/households/" + householdId);
		assertThat(response.getBody()).isEqualTo(detail);
	}

	@Test
	void listAndGet_shouldReturnCallersHouseholds() {
		HouseholdSummary summary = new HouseholdSummary(householdId, "Home", Role.OWNER, 1);
		when(householdService.listForUser(ALICE)).thenReturn(List.of(summary));
		when(householdService.get(ALICE, householdId)).thenReturn(detail);

		assertThat(households.list(jwt)).containsExactly(summary);
		assertThat(households.get(jwt, householdId)).isEqualTo(detail);
	}

	@Test
	void createInvite_shouldExposeOnlyTokenAndExpiry() {
		Instant expiresAt = Instant.now().plusSeconds(60);
		when(householdService.createInvite(ALICE, householdId))
				.thenReturn(new Invite("tok", householdId, ALICE, expiresAt));

		assertThat(households.createInvite(jwt, householdId)).isEqualTo(new InviteResponse("tok", expiresAt));
	}

	@Test
	void leaveAndRemoveMember_shouldDelegateForCaller() {
		UUID bob = UUID.randomUUID();

		households.leave(jwt, householdId);
		households.removeMember(jwt, householdId, bob);

		verify(householdService).leave(ALICE, householdId);
		verify(householdService).removeMember(ALICE, householdId, bob);
	}

	@Test
	void invites_shouldPreviewAndAcceptForCaller() {
		InvitePreview preview = new InvitePreview(householdId, "Home", "Bob", Instant.now(), false);
		when(householdService.previewInvite(ALICE, "tok")).thenReturn(preview);
		when(householdService.acceptInvite(ALICE, "tok")).thenReturn(detail);

		assertThat(inviteController.preview(jwt, "tok")).isEqualTo(preview);
		assertThat(inviteController.accept(jwt, "tok")).isEqualTo(detail);
	}

}
