package com.shoppinglist.household;

import java.time.Instant;
import java.util.UUID;

public record InvitePreview(UUID householdId, String householdName, String invitedBy, Instant expiresAt,
		boolean alreadyMember) {
}
