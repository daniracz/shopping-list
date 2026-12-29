package com.shoppinglist.list;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ListDetail(UUID id, UUID householdId, String householdName, String name, long version,
		Instant createdAt, List<ItemView> items) {
}
