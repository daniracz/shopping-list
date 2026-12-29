package com.shoppinglist.household;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.shoppinglist.user.CurrentUserService;

@RestController
@RequestMapping("/api/households")
public class HouseholdController {

	private final HouseholdService householdService;

	private final CurrentUserService currentUserService;

	public HouseholdController(HouseholdService householdService, CurrentUserService currentUserService) {
		this.householdService = householdService;
		this.currentUserService = currentUserService;
	}

	@GetMapping
	public List<HouseholdSummary> list(@AuthenticationPrincipal Jwt jwt) {
		return householdService.listForUser(userId(jwt));
	}

	@PostMapping
	public ResponseEntity<HouseholdDetail> create(@AuthenticationPrincipal Jwt jwt,
			@Valid @RequestBody CreateHouseholdRequest request) {
		HouseholdDetail created = householdService.create(userId(jwt), request.name());
		return ResponseEntity.created(URI.create("/api/households/" + created.id())).body(created);
	}

	@GetMapping("/{householdId}")
	public HouseholdDetail get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID householdId) {
		return householdService.get(userId(jwt), householdId);
	}

	@PostMapping("/{householdId}/invites")
	@ResponseStatus(HttpStatus.CREATED)
	public InviteResponse createInvite(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID householdId) {
		Invite invite = householdService.createInvite(userId(jwt), householdId);
		return new InviteResponse(invite.getToken(), invite.getExpiresAt());
	}

	@DeleteMapping("/{householdId}/members/me")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void leave(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID householdId) {
		householdService.leave(userId(jwt), householdId);
	}

	@DeleteMapping("/{householdId}/members/{memberId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void removeMember(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID householdId,
			@PathVariable UUID memberId) {
		householdService.removeMember(userId(jwt), householdId, memberId);
	}

	private UUID userId(Jwt jwt) {
		return currentUserService.syncFromToken(jwt).getId();
	}

	public record CreateHouseholdRequest(@NotBlank @Size(max = 100) String name) {
	}

	public record InviteResponse(String token, Instant expiresAt) {
	}

}
