package com.shoppinglist.auth;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

import java.io.IOException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseCreator;
import org.springframework.web.client.RestClient;

import com.shoppinglist.auth.KeycloakAdminClient.NewUser;
import com.shoppinglist.common.BadRequestException;
import com.shoppinglist.common.ConflictException;
import com.shoppinglist.common.ServiceUnavailableException;

/** Error bodies below are the ones Keycloak 26 actually returns for each case. */
class KeycloakAdminClientTest {

	static final String USERS_URI = "http://keycloak.test/admin/realms/shopping-list/users";

	static final NewUser CAROL = new NewUser("carol", "carol@example.com", "Carol", "Test", "correct horse");

	MockRestServiceServer keycloakServer;

	KeycloakAdminClient keycloakAdmin;

	@BeforeEach
	void fakeKeycloak() {
		RestClient.Builder builder = RestClient.builder();
		keycloakServer = MockRestServiceServer.bindTo(builder).build();
		KeycloakTokenClient tokens = mock(KeycloakTokenClient.class);
		when(tokens.serviceAccountToken()).thenReturn("service-token");
		keycloakAdmin = new KeycloakAdminClient(builder, KeycloakTokenClientTest.ISSUER, tokens);
	}

	@Test
	void createsAnEnabledUserWithAPermanentPasswordAsTheServiceAccount() {
		keycloakServer.expect(requestTo(USERS_URI)).andExpect(method(HttpMethod.POST))
				.andExpect(header("Authorization", "Bearer service-token"))
				.andExpect(content().json("""
						{"username":"carol","email":"carol@example.com","firstName":"Carol","lastName":"Test",
						 "enabled":true,
						 "credentials":[{"type":"password","value":"correct horse","temporary":false}]}
						""", JsonCompareMode.STRICT))
				.andRespond(withStatus(HttpStatus.CREATED));

		assertThatCode(() -> keycloakAdmin.createUser(CAROL)).doesNotThrowAnyException();
		keycloakServer.verify();
	}

	@Test
	void takenUsernamesAndEmailsAreConflicts() {
		keycloakServer.expect(requestTo(USERS_URI))
				.andRespond(error(HttpStatus.CONFLICT, "{\"errorMessage\":\"User exists with same username\"}"));
		keycloakServer.expect(requestTo(USERS_URI))
				.andRespond(error(HttpStatus.CONFLICT, "{\"errorMessage\":\"User exists with same email\"}"));

		assertThatThrownBy(() -> keycloakAdmin.createUser(CAROL)).isInstanceOf(ConflictException.class)
				.hasMessageContaining("That username is taken");
		assertThatThrownBy(() -> keycloakAdmin.createUser(CAROL)).isInstanceOf(ConflictException.class)
				.hasMessageContaining("An account with this email already exists");
	}

	@Test
	void profileViolationsAreExplainedPerField() {
		keycloakServer.expect(requestTo(USERS_URI)).andRespond(error(HttpStatus.BAD_REQUEST,
				"{\"field\":\"username\",\"errorMessage\":\"error-invalid-length\",\"params\":[\"username\",3,255]}"));
		keycloakServer.expect(requestTo(USERS_URI)).andRespond(error(HttpStatus.BAD_REQUEST,
				"{\"field\":\"username\",\"errorMessage\":\"error-username-invalid-character\",\"params\":[\"username\"]}"));

		assertThatThrownBy(() -> keycloakAdmin.createUser(CAROL)).isInstanceOf(BadRequestException.class)
				.hasMessageContaining("Username must be 3 to 255 characters");
		assertThatThrownBy(() -> keycloakAdmin.createUser(CAROL)).isInstanceOf(BadRequestException.class)
				.hasMessageContaining("Username can only contain");
	}

	@Test
	void passwordPolicyViolationsUseKeycloaksDescription() {
		keycloakServer.expect(requestTo(USERS_URI)).andRespond(error(HttpStatus.BAD_REQUEST, """
				{"error":"invalidPasswordNotUsernameMessage",
				 "error_description":"Invalid password: must not be equal to the username."}
				"""));

		assertThatThrownBy(() -> keycloakAdmin.createUser(CAROL)).isInstanceOf(BadRequestException.class)
				.hasMessageContaining("must not be equal to the username");
	}

	@Test
	void aServiceAccountWithoutPermissionIsReportedAsUnavailable() {
		keycloakServer.expect(requestTo(USERS_URI))
				.andRespond(error(HttpStatus.FORBIDDEN, "{\"error\":\"HTTP 403 Forbidden\"}"));

		assertThatThrownBy(() -> keycloakAdmin.createUser(CAROL)).isInstanceOf(ServiceUnavailableException.class);
	}

	@Test
	void anUnreachableKeycloakIsReportedAsUnavailable() {
		keycloakServer.expect(requestTo(USERS_URI)).andRespond(request -> {
			throw new IOException("Connection refused");
		});

		assertThatThrownBy(() -> keycloakAdmin.createUser(CAROL)).isInstanceOf(ServiceUnavailableException.class);
	}

	private static ResponseCreator error(HttpStatus status, String body) {
		return withStatus(status).contentType(MediaType.APPLICATION_JSON).body(body);
	}

}
