package com.shoppinglist.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.oauth2.jwt.Jwt;

import com.shoppinglist.user.MeController.MeResponse;

@ExtendWith(MockitoExtension.class)
class MeControllerTest {

	@Mock
	CurrentUserService currentUserService;

	@InjectMocks
	MeController controller;

	@Test
	void me_shouldReturnSyncedProfile() {
		UUID id = UUID.randomUUID();
		Jwt jwt = Jwt.withTokenValue("t").header("alg", "none").subject(id.toString()).build();
		when(currentUserService.syncFromToken(jwt)).thenReturn(new AppUser(id, "Alice", "a@example.com"));

		assertThat(controller.me(jwt)).isEqualTo(new MeResponse(id, "Alice", "a@example.com"));
	}

}
