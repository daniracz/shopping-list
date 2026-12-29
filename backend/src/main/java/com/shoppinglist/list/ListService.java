package com.shoppinglist.list;

import java.util.List;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.shoppinglist.common.NotFoundException;
import com.shoppinglist.household.Household;
import com.shoppinglist.household.HouseholdRepository;
import com.shoppinglist.household.HouseholdService;
import com.shoppinglist.list.ListEvent.ItemDeleted;
import com.shoppinglist.list.ListEvent.ItemSaved;
import com.shoppinglist.list.ListEvent.ItemsCleared;
import com.shoppinglist.list.ListEvent.ListDeleted;
import com.shoppinglist.list.ListEvent.ListRenamed;

/**
 * Lists and items. Writes are idempotent upserts keyed by client-generated ids, and deletes are
 * soft, so the offline outbox can safely replay them. Every change is published as a {@link ListEvent}
 * so clients with the list open see it immediately.
 */
@Service
@Transactional
public class ListService {

	private final ShoppingListRepository lists;

	private final ItemRepository items;

	private final HouseholdService householdService;

	private final HouseholdRepository households;

	private final ApplicationEventPublisher events;

	public ListService(ShoppingListRepository lists, ItemRepository items, HouseholdService householdService,
			HouseholdRepository households, ApplicationEventPublisher events) {
		this.lists = lists;
		this.items = items;
		this.householdService = householdService;
		this.households = households;
		this.events = events;
	}

	@Transactional(readOnly = true)
	public List<ListSummary> listsForHousehold(UUID userId, UUID householdId) {
		householdService.requireMember(userId, householdId);
		return lists.findSummaries(householdId);
	}

	public ListSummary saveList(UUID userId, UUID householdId, UUID listId, String name) {
		householdService.requireMember(userId, householdId);
		lists.findById(listId).ifPresentOrElse(existing -> {
			if (!existing.getHouseholdId().equals(householdId) || existing.isDeleted()) {
				throw new NotFoundException("List not found");
			}
			existing.rename(name.trim());
			events.publishEvent(new ListRenamed(listId, existing.getName()));
		}, () -> lists.save(new ShoppingList(listId, householdId, name.trim())));
		return lists.findSummary(listId).orElseThrow();
	}

	public void deleteList(UUID userId, UUID householdId, UUID listId) {
		householdService.requireMember(userId, householdId);
		lists.findById(listId)
				.filter(list -> list.getHouseholdId().equals(householdId))
				.ifPresent(list -> {
					list.markDeleted();
					events.publishEvent(new ListDeleted(listId));
				});
	}

	@Transactional(readOnly = true)
	public ListDetail getList(UUID userId, UUID listId) {
		ShoppingList list = requireList(userId, listId);
		String householdName = households.findById(list.getHouseholdId()).map(Household::getName).orElseThrow();
		return new ListDetail(list.getId(), list.getHouseholdId(), householdName, list.getName(), list.getVersion(),
				list.getCreatedAt(), items.findViews(listId));
	}

	public ItemView saveItem(UUID userId, UUID listId, UUID itemId, ItemChange change) {
		requireList(userId, listId);
		Item existing = items.findById(itemId).orElse(null);
		if (existing == null) {
			// Fully populate before saving: the generated version forces an immediate INSERT.
			Item created = new Item(itemId, listId, userId);
			apply(created, change, userId);
			items.save(created);
		}
		else if (!existing.getListId().equals(listId) || existing.isDeleted()) {
			throw new NotFoundException("Item not found");
		}
		else {
			apply(existing, change, userId);
		}
		ItemView saved = items.findView(itemId).orElseThrow();
		events.publishEvent(new ItemSaved(listId, saved));
		return saved;
	}

	private static void apply(Item item, ItemChange change, UUID userId) {
		item.update(change.name().trim(), blankToNull(change.quantity()), blankToNull(change.note()));
		item.setDone(change.done(), userId);
	}

	public void deleteItem(UUID userId, UUID listId, UUID itemId) {
		requireList(userId, listId);
		items.findById(itemId).filter(item -> item.getListId().equals(listId)).ifPresent(item -> {
			item.markDeleted();
			events.publishEvent(new ItemDeleted(listId, itemId));
		});
	}

	public int clearDone(UUID userId, UUID listId) {
		requireList(userId, listId);
		int cleared = items.softDeleteDone(listId);
		if (cleared > 0) {
			events.publishEvent(new ItemsCleared(listId));
		}
		return cleared;
	}

	/** The household a member may watch the list through; same 404 rules as reading it. */
	@Transactional(readOnly = true)
	public UUID householdOfList(UUID userId, UUID listId) {
		return requireList(userId, listId).getHouseholdId();
	}

	/** Deleted lists and lists of other households are indistinguishable from missing ones. */
	private ShoppingList requireList(UUID userId, UUID listId) {
		return lists.findById(listId)
				.filter(list -> !list.isDeleted() && householdService.isMember(userId, list.getHouseholdId()))
				.orElseThrow(() -> new NotFoundException("List not found"));
	}

	private static String blankToNull(String value) {
		return value == null || value.isBlank() ? null : value.trim();
	}

	public record ItemChange(String name, String quantity, String note, boolean done) {
	}

}
