package com.shoppinglist.list;

import java.util.UUID;

/**
 * A committed change to one list, published by {@link ListService} so open clients can be updated
 * live. Listeners must react after commit only, so nobody sees a change that was rolled back.
 */
public sealed interface ListEvent {

	UUID listId();

	record ItemSaved(UUID listId, ItemView item) implements ListEvent {
	}

	record ItemDeleted(UUID listId, UUID itemId) implements ListEvent {
	}

	/** Several items went at once; clients reload rather than guess which. */
	record ItemsCleared(UUID listId) implements ListEvent {
	}

	record ListRenamed(UUID listId, String name) implements ListEvent {
	}

	record ListDeleted(UUID listId) implements ListEvent {
	}

}
