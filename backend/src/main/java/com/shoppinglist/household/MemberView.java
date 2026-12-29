package com.shoppinglist.household;

import java.time.Instant;
import java.util.UUID;

import com.shoppinglist.household.Membership.Role;

public record MemberView(UUID userId, String displayName, Role role, Instant joinedAt) {
}
