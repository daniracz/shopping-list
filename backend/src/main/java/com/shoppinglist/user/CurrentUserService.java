package com.shoppinglist.user;

import java.util.Objects;
import java.util.UUID;

import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Keeps a local copy of the Keycloak user so domain tables can reference it.
 * Keycloak stays the source of truth for identity; the row is refreshed from the token.
 */
@Service
public class CurrentUserService {

	private final AppUserRepository users;

	public CurrentUserService(AppUserRepository users) {
		this.users = users;
	}

	@Transactional
	public AppUser syncFromToken(Jwt jwt) {
		UUID id = UUID.fromString(jwt.getSubject());
		String displayName = displayName(jwt);
		String email = jwt.getClaimAsString("email");

		return users.findById(id)
				.map(user -> {
					if (!Objects.equals(user.getDisplayName(), displayName) || !Objects.equals(user.getEmail(), email)) {
						user.updateProfile(displayName, email);
					}
					return user;
				})
				.orElseGet(() -> users.save(new AppUser(id, displayName, email)));
	}

	private static String displayName(Jwt jwt) {
		for (String claim : new String[] { "name", "preferred_username", "email" }) {
			String value = jwt.getClaimAsString(claim);
			if (value != null && !value.isBlank()) {
				return value;
			}
		}
		return jwt.getSubject();
	}

}
