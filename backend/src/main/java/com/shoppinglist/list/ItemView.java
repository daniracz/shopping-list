package com.shoppinglist.list;

import java.time.Instant;
import java.util.UUID;

public record ItemView(UUID id, UUID listId, String name, String quantity, String note, boolean done,
		UUID addedBy, String addedByName, UUID doneBy, long version, Instant createdAt, Instant updatedAt) {
}
