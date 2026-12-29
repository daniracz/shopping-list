package com.shoppinglist.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseCreator;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import com.shoppinglist.common.ForbiddenException;
import com.shoppinglist.common.ServiceUnavailableException;
import com.shoppinglist.common.UnauthorizedException;

/** Error bodies below are the ones Keycloak 26 actually returns for each case. */
class KeycloakTokenClientTest {

	static final String ISSUER = "http://keycloak.test/realms/shopping-list";

	static final String TOKEN_URI = ISSUER + "/protocol/openid-connect/token";

	MockRestServiceServer keycloakServer;

	KeycloakTokenClient keycloak;

	@BeforeEach
	void fakeKeycloak() {
		RestClient.Builder builder = RestClient.builder();
		keycloakServer = MockRestServiceServer.bindTo(builder).build();
		keycloak = new KeycloakTokenClient(builder, ISSUER, "shopping-list-backend", "s3cret");
	}

	@Test
	void signsInWithThePasswordGrantAsTheConfidentialClient() {
		MultiValueMap<String, String> expected = new LinkedMultiValueMap<>();
		expected.add("client_id", "shopping-list-backend");
		expected.add("client_secret", "s3cret");
		expected.add("grant_type", "password");
		expected.add("username", "alice");
		expected.add("password", "correct horse");
		expected.add("scope", "openid profile email offline_access");
		keycloakServer.expect(requestTo(TOKEN_URI)).andExpect(method(HttpMethod.POST))
				.andExpect(content().formData(expected))
				.andRespond(withSuccess("""
						{"access_token":"access","refresh_token":"refresh","expires_in":300,"token_type":"Bearer"}
						""", MediaType.APPLICATION_JSON));

		SessionTokens tokens = keycloak.signIn("alice", "correct horse");

		assertThat(tokens).isEqualTo(new SessionTokens("access", "refresh", 300));
		keycloakServer.verify();
	}

	@Test
	void wrongCredentialsAreUnauthorizedWithoutSayingWhich() {
		keycloakServer.expect(requestTo(TOKEN_URI))
				.andRespond(keycloakError(HttpStatus.UNAUTHORIZED, "invalid_grant", "Invalid user credentials"));

		assertThatThrownBy(() -> keycloak.signIn("alice", "wrong")).isInstanceOf(UnauthorizedException.class)
				.hasMessageContaining("Incorrect username or password");
	}

	@Test
	void accountsWithPendingSetupStepsAreForbidden() {
		keycloakServer.expect(requestTo(TOKEN_URI))
				.andRespond(keycloakError(HttpStatus.BAD_REQUEST, "invalid_grant", "Account is not fully set up"));

		assertThatThrownBy(() -> keycloak.signIn("carol", "pw")).isInstanceOf(ForbiddenException.class)
				.hasMessageContaining("one more step");
	}

	@Test
	void aMisconfiguredClientIsReportedAsUnavailable() {
		keycloakServer.expect(requestTo(TOKEN_URI)).andRespond(keycloakError(HttpStatus.UNAUTHORIZED,
				"unauthorized_client", "Invalid client or Invalid client credentials"));

		assertThatThrownBy(() -> keycloak.signIn("alice", "pw")).isInstanceOf(ServiceUnavailableException.class);
	}

	@Test
	void anUnreachableKeycloakIsReportedAsUnavailable() {
		keycloakServer.expect(requestTo(TOKEN_URI)).andRespond(request -> {
			throw new IOException("Connection refused");
		});

		assertThatThrownBy(() -> keycloak.signIn("alice", "pw")).isInstanceOf(ServiceUnavailableException.class);
	}

	@Test
	void refreshesAndTreatsARejectedRefreshTokenAsAnExpiredSession() {
		keycloakServer.expect(requestTo(TOKEN_URI))
				.andExpect(content().formDataContains(Map.of("grant_type", "refresh_token", "refresh_token", "old")))
				.andRespond(withSuccess("""
						{"access_token":"new-access","refresh_token":"new-refresh","expires_in":300}
						""", MediaType.APPLICATION_JSON));
		keycloakServer.expect(requestTo(TOKEN_URI))
				.andRespond(keycloakError(HttpStatus.BAD_REQUEST, "invalid_grant", "Invalid refresh token"));

		assertThat(keycloak.refresh("old").accessToken()).isEqualTo("new-access");
		assertThatThrownBy(() -> keycloak.refresh("stale")).isInstanceOf(UnauthorizedException.class)
				.hasMessageContaining("session has expired");
	}

	@Test
	void getsAServiceAccountTokenWithTheClientCredentialsGrant() {
		keycloakServer.expect(requestTo(TOKEN_URI))
				.andExpect(content().formDataContains(Map.of("grant_type", "client_credentials",
						"client_id", "shopping-list-backend", "client_secret", "s3cret")))
				.andRespond(withSuccess("""
						{"access_token":"service-token","expires_in":300,"token_type":"Bearer"}
						""", MediaType.APPLICATION_JSON));
		keycloakServer.expect(requestTo(TOKEN_URI)).andRespond(keycloakError(HttpStatus.UNAUTHORIZED,
				"unauthorized_client", "Client not enabled to retrieve service account"));

		assertThat(keycloak.serviceAccountToken()).isEqualTo("service-token");
		assertThatThrownBy(keycloak::serviceAccountToken).isInstanceOf(ServiceUnavailableException.class);
	}

	@Test
	void revokingNeverFailsSignOut() {
		keycloakServer.expect(requestTo(ISSUER + "/protocol/openid-connect/revoke"))
				.andExpect(content().formDataContains(Map.of("token", "refresh", "token_type_hint", "refresh_token")))
				.andRespond(withServerError());

		assertThatCode(() -> keycloak.revoke("refresh")).doesNotThrowAnyException();
		keycloakServer.verify();
	}

	private static ResponseCreator keycloakError(HttpStatus status, String error, String description) {
		return withStatus(status).contentType(MediaType.APPLICATION_JSON)
				.body("{\"error\":\"" + error + "\",\"error_description\":\"" + description + "\"}");
	}

}
