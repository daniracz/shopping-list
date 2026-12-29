package com.shoppinglist;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import java.util.UUID;

import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** A fake Keycloak user with a random id; create fresh ones per test to avoid shared database state. */
public record TestUser(UUID id, String name) {

	public TestUser(String name) {
		this(UUID.randomUUID(), name);
	}

	public RequestPostProcessor token() {
		return jwt().jwt(j -> j.subject(id.toString()).claim("name", name))
				.authorities(new SimpleGrantedAuthority("ROLE_user"));
	}

}
