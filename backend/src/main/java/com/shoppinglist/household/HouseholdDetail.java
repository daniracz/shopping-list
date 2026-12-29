package com.shoppinglist.household;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.shoppinglist.household.Membership.Role;

public record HouseholdDetail(UUID id, String name, Role myRole, Instant createdAt, List<MemberView> members) {
}
