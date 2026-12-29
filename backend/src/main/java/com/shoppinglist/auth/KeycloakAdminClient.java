package com.shoppinglist.auth;

import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.shoppinglist.common.BadRequestException;
import com.shoppinglist.common.ConflictException;
import com.shoppinglist.common.ServiceUnavailableException;

/**
 * Creates users through the Keycloak Admin REST API for the in-app registration page (F-29). Calls are made
 * as the service account of the {@code app.keycloak.client-id} client, which holds {@code realm-management}'s
 * {@code manage-users} role. New users get the realm's default roles, which include {@code user}.
 */
@Component
public class KeycloakAdminClient {

	private static final String UNAVAILABLE = "Registration is unavailable right now. Try again in a moment.";

	private static final Logger log = LoggerFactory.getLogger(KeycloakAdminClient.class);

	private final RestClient http;

	private final String usersUri;

	private final KeycloakTokenClient tokens;

	@Autowired
	public KeycloakAdminClient(@Value("${spring.security.oauth2.resourceserver.jwt.issuer-uri}") String issuerUri,
			KeycloakTokenClient tokens) {
		this(RestClient.builder(), issuerUri, tokens);
	}

	KeycloakAdminClient(RestClient.Builder http, String issuerUri, KeycloakTokenClient tokens) {
		this.http = http.build();
		// http://host/realms/{realm} -> http://host/admin/realms/{realm}/users
		this.usersUri = issuerUri.replaceFirst("/realms/", "/admin/realms/") + "/users";
		this.tokens = tokens;
	}

	/** Creates an enabled user with a permanent password; Keycloak's username, profile and password rules apply. */
	public void createUser(NewUser user) {
		Map<String, Object> representation = Map.of(
				"username", user.username(),
				"email", user.email(),
				"firstName", user.firstName(),
				"lastName", user.lastName(),
				"enabled", true,
				"credentials", List.of(Map.of("type", "password", "value", user.password(), "temporary", false)));
		try {
			http.post().uri(usersUri).headers(headers -> headers.setBearerAuth(tokens.serviceAccountToken()))
					.contentType(MediaType.APPLICATION_JSON).body(representation).retrieve().toBodilessEntity();
		}
		catch (ResourceAccessException ex) {
			log.warn("Keycloak is unreachable: {}", ex.getMessage());
			throw new ServiceUnavailableException(UNAVAILABLE);
		}
		catch (RestClientResponseException ex) {
			throw rejected(ex);
		}
	}

	private static RuntimeException rejected(RestClientResponseException ex) {
		AdminError error = errorOf(ex);
		if (ex.getStatusCode().isSameCodeAs(HttpStatus.CONFLICT)) {
			return new ConflictException("User exists with same email".equals(error.errorMessage())
					? "An account with this email already exists"
					: "That username is taken");
		}
		if (ex.getStatusCode().isSameCodeAs(HttpStatus.BAD_REQUEST)) {
			// Password policy: Keycloak's own description is already readable ("Invalid password: minimum length 8.").
			if (error.description() != null) {
				return new BadRequestException(error.description());
			}
			if (error.field() != null) {
				return new BadRequestException(error.describe());
			}
		}
		// Anything else (401/403 from a service account without manage-users, 5xx) is our setup, not the user.
		log.error("Keycloak user creation failed with {}: {}", ex.getStatusCode(), ex.getResponseBodyAsString());
		return new ServiceUnavailableException(UNAVAILABLE);
	}

	private static AdminError errorOf(RestClientResponseException ex) {
		try {
			AdminError error = ex.getResponseBodyAs(AdminError.class);
			return error != null ? error : AdminError.UNKNOWN;
		}
		catch (RuntimeException unreadable) {
			return AdminError.UNKNOWN;
		}
	}

	public record NewUser(String username, String email, String firstName, String lastName, String password) {

		@Override
		public String toString() {
			return "NewUser[username=" + username + "]"; // keep the password out of logs
		}

	}

	/**
	 * Keycloak answers duplicates with {@code errorMessage}, user-profile violations with {@code field},
	 * {@code errorMessage} and {@code params}, and password-policy violations with {@code error} and
	 * {@code error_description}.
	 */
	@JsonIgnoreProperties(ignoreUnknown = true)
	record AdminError(String field, String errorMessage, List<Object> params, String error,
			@JsonProperty("error_description") String description) {

		static final AdminError UNKNOWN = new AdminError(null, null, null, null, null);

		String describe() {
			String label = switch (field) {
				case "username" -> "Username";
				case "email" -> "Email";
				case "firstName" -> "First name";
				case "lastName" -> "Last name";
				default -> field;
			};
			return switch (String.valueOf(errorMessage)) {
				case "error-invalid-email" -> "Enter a valid email address";
				case "error-invalid-length" -> params != null && params.size() >= 3
						? label + " must be " + params.get(1) + " to " + params.get(2) + " characters"
						: label + " has the wrong length";
				case "error-username-invalid-character" -> "Username can only contain letters, numbers and . _ - @";
				case "error-person-name-invalid-character" -> label + " contains characters that aren't allowed";
				case "error-user-attribute-required" -> label + " is required";
				default -> label + " isn't valid";
			};
		}

	}

}
