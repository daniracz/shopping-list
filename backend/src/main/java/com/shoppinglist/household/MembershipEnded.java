package com.shoppinglist.household;

import java.util.UUID;

/** Published when a user leaves or is removed from a household, so their live connections can be cut. */
public record MembershipEnded(UUID householdId, UUID userId) {
}
