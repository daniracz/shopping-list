package com.shoppinglist.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;

import com.shoppinglist.TestcontainersConfiguration;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class MeControllerTest {

	@Autowired
	MockMvc mvc;

	@Autowired
	AppUserRepository users;

	@Test
	void rejectsAnonymousRequests() throws Exception {
		mvc.perform(get("/api/me")).andExpect(status().isUnauthorized());
	}

	@Test
	void rejectsTokenWithoutUserRole() throws Exception {
		mvc.perform(get("/api/me").with(jwt())).andExpect(status().isForbidden());
	}

	@Test
	void createsLocalUserFromToken() throws Exception {
		UUID sub = UUID.randomUUID();

		mvc.perform(get("/api/me").with(jwt()
				.jwt(j -> j.subject(sub.toString())
						.claim("name", "Alice Test")
						.claim("email", "alice@example.com")
						.claim("realm_access", Map.of("roles", List.of("user"))))
				.authorities(new SimpleGrantedAuthority("ROLE_user"))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(sub.toString()))
				.andExpect(jsonPath("$.displayName").value("Alice Test"));

		assertThat(users.findById(sub)).isPresent();
	}

}
