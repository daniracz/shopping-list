package com.shoppinglist.household;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.shoppinglist.user.CurrentUserService;

@RestController
@RequestMapping("/api/invites")
public class InviteController {

	private final HouseholdService householdService;

	private final CurrentUserService currentUserService;

	public InviteController(HouseholdService householdService, CurrentUserService currentUserService) {
		this.householdService = householdService;
		this.currentUserService = currentUserService;
	}

	@GetMapping("/{token}")
	public InvitePreview preview(@AuthenticationPrincipal Jwt jwt, @PathVariable String token) {
		return householdService.previewInvite(currentUserService.syncFromToken(jwt).getId(), token);
	}

	@PostMapping("/{token}/accept")
	public HouseholdDetail accept(@AuthenticationPrincipal Jwt jwt, @PathVariable String token) {
		return householdService.acceptInvite(currentUserService.syncFromToken(jwt).getId(), token);
	}

}
