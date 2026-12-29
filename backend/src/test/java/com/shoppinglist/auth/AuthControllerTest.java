package com.shoppinglist.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.shoppinglist.auth.AuthController.LoginRequest;
import com.shoppinglist.auth.AuthController.RefreshRequest;
import com.shoppinglist.auth.AuthController.RegisterRequest;
import com.shoppinglist.auth.KeycloakAdminClient.NewUser;
import com.shoppinglist.common.ConflictException;

@ExtendWith(MockitoExtension.class)
class AuthControllerTest {

	final SessionTokens tokens = new SessionTokens("access", "refresh", 300);

	@Mock
	KeycloakTokenClient keycloak;

	@Mock
	KeycloakAdminClient keycloakAdmin;

	@InjectMocks
	AuthController controller;

	@Test
	void login_shouldTrimUsernameButNotPassword() {
		when(keycloak.signIn("alice", " pw ")).thenReturn(tokens);

		assertThat(controller.login(new LoginRequest("  alice ", " pw "))).isEqualTo(tokens);
	}

	@Test
	void register_shouldCreateUserWithTrimmedFieldsThenSignIn() {
		when(keycloak.signIn("carol", "correct horse")).thenReturn(tokens);

		SessionTokens result = controller.register(
				new RegisterRequest(" carol ", " carol@example.com ", " Carol ", " Test ", "correct horse"));

		assertThat(result).isEqualTo(tokens);
		InOrder order = inOrder(keycloakAdmin, keycloak);
		order.verify(keycloakAdmin).createUser(new NewUser("carol", "carol@example.com", "Carol", "Test", "correct horse"));
		order.verify(keycloak).signIn("carol", "correct horse");
	}

	@Test
	void register_shouldNotSignIn_whenUserCannotBeCreated() {
		doThrow(new ConflictException("Username already taken")).when(keycloakAdmin).createUser(any());

		assertThatThrownBy(() -> controller.register(new RegisterRequest("carol", "c@example.com", "C", "T", "password1")))
				.isInstanceOf(ConflictException.class);
		verifyNoInteractions(keycloak);
	}

	@Test
	void refreshAndLogout_shouldPassTheRefreshToken() {
		when(keycloak.refresh("r")).thenReturn(tokens);

		assertThat(controller.refresh(new RefreshRequest("r"))).isEqualTo(tokens);
		controller.logout(new RefreshRequest("r"));

		verify(keycloak).revoke("r");
	}

}
