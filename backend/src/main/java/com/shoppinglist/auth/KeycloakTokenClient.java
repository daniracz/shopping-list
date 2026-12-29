package com.shoppinglist.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.shoppinglist.common.ForbiddenException;
import com.shoppinglist.common.ServiceUnavailableException;
import com.shoppinglist.common.UnauthorizedException;

/**
 * Talks to Keycloak's token endpoints on behalf of the in-app login page, authenticating as the
 * confidential {@code app.keycloak.client-id} client. Passwords pass straight through and are never
 * stored or logged; Keycloak's brute-force protection (enabled in the realm) limits guessing.
 */
@Component
public class KeycloakTokenClient {

	/** Same scopes the browser asked for before: offline_access keeps an installed PWA signed in. */
	private static final String SCOPE = "openid profile email offline_access";

	private static final String UNAVAILABLE = "Sign-in is unavailable right now. Try again in a moment.";

	private static final Logger log = LoggerFactory.getLogger(KeycloakTokenClient.class);

	private final RestClient http;

	private final String tokenUri;

	private final String revokeUri;

	private final String clientId;

	private final String clientSecret;

	@Autowired
	public KeycloakTokenClient(@Value("${spring.security.oauth2.resourceserver.jwt.issuer-uri}") String issuerUri,
			@Value("${app.keycloak.client-id}") String clientId,
			@Value("${app.keycloak.client-secret}") String clientSecret) {
		this(RestClient.builder(), issuerUri, clientId, clientSecret);
	}

	KeycloakTokenClient(RestClient.Builder http, String issuerUri, String clientId, String clientSecret) {
		this.http = http.build();
		this.tokenUri = issuerUri + "/protocol/openid-connect/token";
		this.revokeUri = issuerUri + "/protocol/openid-connect/revoke";
		this.clientId = clientId;
		this.clientSecret = clientSecret;
	}

	public SessionTokens signIn(String username, String password) {
		MultiValueMap<String, String> form = clientForm();
		form.add("grant_type", "password");
		form.add("username", username);
		form.add("password", password);
		form.add("scope", SCOPE);
		try {
			return requestTokens(form);
		}
		catch (RestClientResponseException ex) {
			KeycloakError error = errorOf(ex);
			if (!error.is("invalid_grant")) {
				throw misconfigured(ex, error);
			}
			// Required actions (verify email, update password, OTP setup) can't be completed via this grant.
			if ("Account is not fully set up".equals(error.description())) {
				throw new ForbiddenException("Your account needs one more step, such as verifying your email, "
						+ "before you can sign in here.");
			}
			// Same message for unknown users and wrong passwords, so usernames can't be probed.
			throw new UnauthorizedException("Incorrect username or password");
		}
	}

	public SessionTokens refresh(String refreshToken) {
		MultiValueMap<String, String> form = clientForm();
		form.add("grant_type", "refresh_token");
		form.add("refresh_token", refreshToken);
		try {
			return requestTokens(form);
		}
		catch (RestClientResponseException ex) {
			KeycloakError error = errorOf(ex);
			if (!error.is("invalid_grant")) {
				throw misconfigured(ex, error);
			}
			throw new UnauthorizedException("Your session has expired. Sign in again.");
		}
	}

	/** An access token for the client's own service account, used to call the Keycloak Admin API. */
	public String serviceAccountToken() {
		MultiValueMap<String, String> form = clientForm();
		form.add("grant_type", "client_credentials");
		try {
			return requestTokens(form).accessToken();
		}
		catch (RestClientResponseException ex) {
			throw misconfigured(ex, errorOf(ex));
		}
	}

	/** Ends the Keycloak session behind the refresh token. Best effort: signing out locally must always work. */
	public void revoke(String refreshToken) {
		MultiValueMap<String, String> form = clientForm();
		form.add("token", refreshToken);
		form.add("token_type_hint", "refresh_token");
		try {
			http.post().uri(revokeUri).contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form)
					.retrieve().toBodilessEntity();
		}
		catch (RestClientException ex) {
			log.warn("Revoking a refresh token failed: {}", ex.getMessage());
		}
	}

	private SessionTokens requestTokens(MultiValueMap<String, String> form) {
		try {
			TokenResponse tokens = http.post().uri(tokenUri).contentType(MediaType.APPLICATION_FORM_URLENCODED)
					.body(form).retrieve().body(TokenResponse.class);
			return new SessionTokens(tokens.accessToken(), tokens.refreshToken(), tokens.expiresIn());
		}
		catch (ResourceAccessException ex) {
			log.warn("Keycloak is unreachable: {}", ex.getMessage());
			throw new ServiceUnavailableException(UNAVAILABLE);
		}
	}

	private MultiValueMap<String, String> clientForm() {
		MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
		form.add("client_id", clientId);
		form.add("client_secret", clientSecret);
		return form;
	}

	/** Anything other than a rejected grant means our client setup is wrong or Keycloak is failing. */
	private static ServiceUnavailableException misconfigured(RestClientResponseException ex, KeycloakError error) {
		log.error("Keycloak token request failed with {}: {} ({})", ex.getStatusCode(), error.error(),
				error.description());
		return new ServiceUnavailableException(UNAVAILABLE);
	}

	private static KeycloakError errorOf(RestClientResponseException ex) {
		try {
			KeycloakError error = ex.getResponseBodyAs(KeycloakError.class);
			return error != null ? error : KeycloakError.UNKNOWN;
		}
		catch (RuntimeException unreadable) {
			return KeycloakError.UNKNOWN;
		}
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record TokenResponse(@JsonProperty("access_token") String accessToken,
			@JsonProperty("refresh_token") String refreshToken, @JsonProperty("expires_in") long expiresIn) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record KeycloakError(String error, @JsonProperty("error_description") String description) {

		static final KeycloakError UNKNOWN = new KeycloakError(null, null);

		boolean is(String code) {
			return code.equals(error);
		}

	}

}
