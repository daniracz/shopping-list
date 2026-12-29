package com.shoppinglist.household;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class InviteTest {

	final Instant expiresAt = Instant.parse("2026-01-08T12:00:00Z");

	final Invite invite = new Invite("token", UUID.randomUUID(), UUID.randomUUID(), expiresAt);

	@Test
	void isExpired_shouldBeFalseBeforeAndTrueFromExpiry() {
		assertThat(invite.isExpired(expiresAt.minusMillis(1))).isFalse();
		assertThat(invite.isExpired(expiresAt)).isTrue();
		assertThat(invite.isExpired(expiresAt.plusMillis(1))).isTrue();
	}

	@Test
	void markUsed_shouldRecordWhoRedeemedIt() {
		UUID bob = UUID.randomUUID();
		assertThat(invite.isUsed()).isFalse();
		assertThat(invite.isUsedBy(bob)).isFalse();

		invite.markUsed(bob, expiresAt.minusSeconds(60));

		assertThat(invite.isUsed()).isTrue();
		assertThat(invite.isUsedBy(bob)).isTrue();
		assertThat(invite.isUsedBy(UUID.randomUUID())).isFalse();
	}

}
