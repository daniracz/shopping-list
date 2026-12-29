package com.shoppinglist.list;

import java.time.Instant;
import java.util.UUID;

public record ListSummary(UUID id, String name, long openCount, long totalCount, long version, Instant createdAt) {
}
