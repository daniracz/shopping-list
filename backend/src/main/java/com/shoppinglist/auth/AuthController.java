package com.shoppinglist.auth;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.shoppinglist.auth.KeycloakAdminClient.NewUser;

/**
 * In-app login (F-26) and registration (F-29): the frontend sends credentials here and the backend exchanges
 * them with Keycloak. The tokens returned are ordinary Keycloak access tokens, so the rest of the API validates them as before.
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

	private final KeycloakTokenClient keycloak;

	private final KeycloakAdminClient keycloakAdmin;

	public AuthController(KeycloakTokenClient keycloak, KeycloakAdminClient keycloakAdmin) {
		this.keycloak = keycloak;
		this.keycloakAdmin = keycloakAdmin;
	}

	@PostMapping("/login")
	public SessionTokens login(@Valid @RequestBody LoginRequest request) {
		return keycloak.signIn(request.username().trim(), request.password());
	}

	/** In-app registration (F-29): creates the Keycloak user, then signs them straight in. */
	@PostMapping("/register")
	@ResponseStatus(HttpStatus.CREATED)
	public SessionTokens register(@Valid @RequestBody RegisterRequest request) {
		String username = request.username().trim();
		keycloakAdmin.createUser(new NewUser(username, request.email().trim(), request.firstName().trim(),
				request.lastName().trim(), request.password()));
		return keycloak.signIn(username, request.password());
	}

	@PostMapping("/refresh")
	public SessionTokens refresh(@Valid @RequestBody RefreshRequest request) {
		return keycloak.refresh(request.refreshToken());
	}

	@PostMapping("/logout")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void logout(@Valid @RequestBody RefreshRequest request) {
		keycloak.revoke(request.refreshToken());
	}

	public record LoginRequest(@NotBlank @Size(max = 255) String username, @NotBlank @Size(max = 1024) String password) {
	}

	/** Minimum password length is enforced here because the realm has no password policy of its own. */
	public record RegisterRequest(@NotBlank @Size(min = 3, max = 255) String username,
			@NotBlank @Email @Size(max = 255) String email, @NotBlank @Size(max = 255) String firstName,
			@NotBlank @Size(max = 255) String lastName, @NotBlank @Size(min = 8, max = 1024) String password) {
	}

	public record RefreshRequest(@NotBlank @Size(max = 8192) String refreshToken) {
	}

}
