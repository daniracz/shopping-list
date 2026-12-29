package com.shoppinglist.auth;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.shoppinglist.TestcontainersConfiguration;
import com.shoppinglist.auth.KeycloakAdminClient.NewUser;
import com.shoppinglist.common.ConflictException;
import com.shoppinglist.common.UnauthorizedException;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class AuthControllerTest {

	@Autowired
	MockMvc mvc;

	@MockitoBean
	KeycloakTokenClient keycloak;

	@MockitoBean
	KeycloakAdminClient keycloakAdmin;

	@Test
	void signsInWithoutATokenAndReturnsKeycloaksTokens() throws Exception {
		when(keycloak.signIn("alice", "correct horse")).thenReturn(new SessionTokens("access", "refresh", 300));

		postJson("/api/auth/login", "{\"username\":\"  alice \",\"password\":\"correct horse\"}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.accessToken").value("access"))
				.andExpect(jsonPath("$.refreshToken").value("refresh"))
				.andExpect(jsonPath("$.expiresIn").value(300));
	}

	@Test
	void rejectedCredentialsComeBackAsAProblemDetail() throws Exception {
		when(keycloak.signIn("alice", "wrong")).thenThrow(new UnauthorizedException("Incorrect username or password"));

		postJson("/api/auth/login", "{\"username\":\"alice\",\"password\":\"wrong\"}")
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.detail").value("Incorrect username or password"));
	}

	@Test
	void validatesInputBeforeCallingKeycloak() throws Exception {
		postJson("/api/auth/login", "{\"username\":\"alice\",\"password\":\"\"}").andExpect(status().isBadRequest());
		postJson("/api/auth/login", "{\"username\":\" \",\"password\":\"pw\"}").andExpect(status().isBadRequest());
		postJson("/api/auth/refresh", "{}").andExpect(status().isBadRequest());

		verifyNoInteractions(keycloak);
	}

	@Test
	void registersTheUserInKeycloakAndSignsThemIn() throws Exception {
		when(keycloak.signIn("carol", "correct horse")).thenReturn(new SessionTokens("access", "refresh", 300));

		postJson("/api/auth/register", """
				{"username":" carol ","email":"carol@example.com","firstName":"Carol ","lastName":" Test",
				 "password":"correct horse"}
				""")
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.accessToken").value("access"))
				.andExpect(jsonPath("$.refreshToken").value("refresh"));

		InOrder order = inOrder(keycloakAdmin, keycloak);
		order.verify(keycloakAdmin)
				.createUser(new NewUser("carol", "carol@example.com", "Carol", "Test", "correct horse"));
		order.verify(keycloak).signIn("carol", "correct horse");
	}

	@Test
	void aTakenUsernameComesBackAsAProblemDetailWithoutSigningIn() throws Exception {
		doThrow(new ConflictException("That username is taken")).when(keycloakAdmin).createUser(any());

		postJson("/api/auth/register", """
				{"username":"alice","email":"a@example.com","firstName":"A","lastName":"B","password":"correct horse"}
				""")
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value("That username is taken"));

		verifyNoInteractions(keycloak);
	}

	@Test
	void validatesRegistrationBeforeCallingKeycloak() throws Exception {
		String valid = """
				{"username":"carol","email":"carol@example.com","firstName":"Carol","lastName":"Test","password":"%s"}
				""";
		postJson("/api/auth/register", valid.formatted("short")).andExpect(status().isBadRequest());
		postJson("/api/auth/register", valid.formatted("correct horse").replace("carol@example.com", "not-an-email"))
				.andExpect(status().isBadRequest());
		postJson("/api/auth/register", valid.formatted("correct horse").replace("\"Test\"", "\" \""))
				.andExpect(status().isBadRequest());

		verifyNoInteractions(keycloakAdmin, keycloak);
	}

	@Test
	void refreshesAndSignsOut() throws Exception {
		when(keycloak.refresh("refresh")).thenReturn(new SessionTokens("access-2", "refresh-2", 300));

		postJson("/api/auth/refresh", "{\"refreshToken\":\"refresh\"}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.accessToken").value("access-2"));
		postJson("/api/auth/logout", "{\"refreshToken\":\"refresh-2\"}").andExpect(status().isNoContent());

		verify(keycloak).revoke("refresh-2");
	}

	@Test
	void theRestOfTheApiStillRequiresAToken() throws Exception {
		mvc.perform(get("/api/households")).andExpect(status().isUnauthorized());
		mvc.perform(get("/api/me")).andExpect(status().isUnauthorized());
	}

	private ResultActions postJson(String path, String json) throws Exception {
		return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(json));
	}

}
