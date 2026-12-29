package com.shoppinglist.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.oauth2.jwt.Jwt;

@ExtendWith(MockitoExtension.class)
class CurrentUserServiceTest {

	final UUID id = UUID.randomUUID();

	@Mock
	AppUserRepository users;

	@InjectMocks
	CurrentUserService service;

	@Test
	void syncFromToken_shouldCreateUserFromClaims_whenUnknown() {
		when(users.save(any(AppUser.class))).thenAnswer(call -> call.getArgument(0));

		AppUser user = service.syncFromToken(jwt(c -> c.claim("name", "Alice Test").claim("email", "a@example.com")));

		assertThat(user.getId()).isEqualTo(id);
		assertThat(user.getDisplayName()).isEqualTo("Alice Test");
		assertThat(user.getEmail()).isEqualTo("a@example.com");
	}

	@Test
	void syncFromToken_shouldFallBackThroughUsernameEmailAndSubject_forDisplayName() {
		when(users.save(any(AppUser.class))).thenAnswer(call -> call.getArgument(0));

		assertThat(service.syncFromToken(jwt(c -> c.claim("name", " ").claim("preferred_username", "alice")))
				.getDisplayName()).isEqualTo("alice");
		assertThat(service.syncFromToken(jwt(c -> c.claim("email", "a@example.com"))).getDisplayName())
				.isEqualTo("a@example.com");
		assertThat(service.syncFromToken(jwt(c -> {
		})).getDisplayName()).isEqualTo(id.toString());
	}

	@Test
	void syncFromToken_shouldUpdateProfile_whenClaimsChanged() {
		AppUser existing = new AppUser(id, "Old Name", "old@example.com");
		when(users.findById(id)).thenReturn(Optional.of(existing));

		AppUser user = service.syncFromToken(jwt(c -> c.claim("name", "New Name").claim("email", "new@example.com")));

		assertThat(user).isSameAs(existing);
		assertThat(user.getDisplayName()).isEqualTo("New Name");
		assertThat(user.getEmail()).isEqualTo("new@example.com");
		verify(users, never()).save(any());
	}

	@Test
	void syncFromToken_shouldClearEmail_whenClaimIsRemoved() {
		AppUser existing = new AppUser(id, "Alice", "a@example.com");
		when(users.findById(id)).thenReturn(Optional.of(existing));

		assertThat(service.syncFromToken(jwt(c -> c.claim("name", "Alice"))).getEmail()).isNull();
		verify(users, never()).save(any());
	}

	@Test
	void syncFromToken_shouldReject_whenSubjectIsNotAUuid() {
		Jwt jwt = Jwt.withTokenValue("t").header("alg", "none").subject("not-a-uuid").build();

		assertThatThrownBy(() -> service.syncFromToken(jwt)).isInstanceOf(IllegalArgumentException.class);
	}

	private Jwt jwt(Consumer<Jwt.Builder> claims) {
		Jwt.Builder builder = Jwt.withTokenValue("t").header("alg", "none").subject(id.toString());
		claims.accept(builder);
		return builder.build();
	}

}
