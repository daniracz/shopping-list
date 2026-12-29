package com.shoppinglist.household;

import java.util.UUID;

import com.shoppinglist.household.Membership.Role;

public record HouseholdSummary(UUID id, String name, Role myRole, long memberCount) {
}
