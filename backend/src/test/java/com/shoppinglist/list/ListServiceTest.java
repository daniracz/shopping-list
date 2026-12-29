package com.shoppinglist.list;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import com.shoppinglist.common.NotFoundException;
import com.shoppinglist.household.Household;
import com.shoppinglist.household.HouseholdRepository;
import com.shoppinglist.household.HouseholdService;
import com.shoppinglist.list.ListEvent.ItemDeleted;
import com.shoppinglist.list.ListEvent.ItemSaved;
import com.shoppinglist.list.ListEvent.ItemsCleared;
import com.shoppinglist.list.ListEvent.ListDeleted;
import com.shoppinglist.list.ListEvent.ListRenamed;
import com.shoppinglist.list.ListService.ItemChange;

@ExtendWith(MockitoExtension.class)
class ListServiceTest {

	static final UUID ALICE = UUID.randomUUID();

	static final UUID OUTSIDER = UUID.randomUUID();

	static final UUID HOUSEHOLD = UUID.randomUUID();

	static final UUID OTHER_HOUSEHOLD = UUID.randomUUID();

	@Mock
	ShoppingListRepository lists;

	@Mock
	ItemRepository items;

	@Mock
	HouseholdService householdService;

	@Mock
	HouseholdRepository households;

	@Mock
	ApplicationEventPublisher events;

	@InjectMocks
	ListService service;

	final UUID listId = UUID.randomUUID();

	final UUID itemId = UUID.randomUUID();

	// --- lists

	@Test
	void listsForHousehold_shouldReturnSummaries_whenMember() {
		List<ListSummary> summaries = List.of(summary("Groceries"));
		when(lists.findSummaries(HOUSEHOLD)).thenReturn(summaries);

		assertThat(service.listsForHousehold(ALICE, HOUSEHOLD)).isEqualTo(summaries);
		verify(householdService).requireMember(ALICE, HOUSEHOLD);
	}

	@Test
	void listsForHousehold_shouldPropagateNotFound_whenNotMember() {
		notAMember(OUTSIDER, HOUSEHOLD);

		assertThatThrownBy(() -> service.listsForHousehold(OUTSIDER, HOUSEHOLD)).isInstanceOf(NotFoundException.class);
		verifyNoInteractions(lists);
	}

	@Test
	void saveList_shouldCreateWithTrimmedNameAndNoEvent_whenNew() {
		ListSummary summary = summary("Groceries");
		when(lists.findSummary(listId)).thenReturn(Optional.of(summary));

		assertThat(service.saveList(ALICE, HOUSEHOLD, listId, "  Groceries ")).isEqualTo(summary);

		ArgumentCaptor<ShoppingList> saved = ArgumentCaptor.forClass(ShoppingList.class);
		verify(lists).save(saved.capture());
		assertThat(saved.getValue().getId()).isEqualTo(listId);
		assertThat(saved.getValue().getHouseholdId()).isEqualTo(HOUSEHOLD);
		assertThat(saved.getValue().getName()).isEqualTo("Groceries");
		verifyNoInteractions(events);
	}

	@Test
	void saveList_shouldRenameAndPublishEvent_whenExisting() {
		ShoppingList existing = existingList(HOUSEHOLD);
		when(lists.findSummary(listId)).thenReturn(Optional.of(summary("Weekly")));

		service.saveList(ALICE, HOUSEHOLD, listId, " Weekly ");

		assertThat(existing.getName()).isEqualTo("Weekly");
		verify(events).publishEvent(new ListRenamed(listId, "Weekly"));
		verify(lists, never()).save(any());
	}

	@Test
	void saveList_shouldThrowNotFound_whenListBelongsToOtherHousehold() {
		ShoppingList existing = existingList(OTHER_HOUSEHOLD);

		assertThatThrownBy(() -> service.saveList(ALICE, HOUSEHOLD, listId, "Stolen"))
				.isInstanceOf(NotFoundException.class);
		assertThat(existing.getName()).isEqualTo("Groceries");
		verifyNoInteractions(events);
	}

	@Test
	void saveList_shouldThrowNotFound_whenListIsDeleted() {
		existingList(HOUSEHOLD).markDeleted();

		assertThatThrownBy(() -> service.saveList(ALICE, HOUSEHOLD, listId, "Revived"))
				.isInstanceOf(NotFoundException.class);
		verifyNoInteractions(events);
	}

	@Test
	void saveList_shouldPropagateNotFound_whenNotMember() {
		notAMember(OUTSIDER, HOUSEHOLD);

		assertThatThrownBy(() -> service.saveList(OUTSIDER, HOUSEHOLD, listId, "x"))
				.isInstanceOf(NotFoundException.class);
		verifyNoInteractions(lists);
	}

	@Test
	void deleteList_shouldSoftDeleteAndPublishEvent() {
		ShoppingList existing = existingList(HOUSEHOLD);

		service.deleteList(ALICE, HOUSEHOLD, listId);

		assertThat(existing.isDeleted()).isTrue();
		verify(events).publishEvent(new ListDeleted(listId));
	}

	@Test
	void deleteList_shouldDoNothing_whenListIsMissingOrInOtherHousehold() {
		service.deleteList(ALICE, HOUSEHOLD, UUID.randomUUID());
		ShoppingList foreign = existingList(OTHER_HOUSEHOLD);
		service.deleteList(ALICE, HOUSEHOLD, listId);

		assertThat(foreign.isDeleted()).isFalse();
		verifyNoInteractions(events);
	}

	@Test
	void getList_shouldReturnListWithHouseholdNameAndItems() {
		ShoppingList list = visibleList();
		ItemView milk = itemView("Milk");
		when(households.findById(HOUSEHOLD)).thenReturn(Optional.of(new Household("Home", ALICE)));
		when(items.findViews(listId)).thenReturn(List.of(milk));

		ListDetail detail = service.getList(ALICE, listId);

		assertThat(detail.id()).isEqualTo(listId);
		assertThat(detail.householdId()).isEqualTo(HOUSEHOLD);
		assertThat(detail.householdName()).isEqualTo("Home");
		assertThat(detail.name()).isEqualTo(list.getName());
		assertThat(detail.items()).containsExactly(milk);
	}

	@Test
	void getList_shouldThrowNotFound_whenMissingDeletedOrNotMember() {
		assertThatThrownBy(() -> service.getList(ALICE, listId)).isInstanceOf(NotFoundException.class);

		ShoppingList list = existingList(HOUSEHOLD);
		assertThatThrownBy(() -> service.getList(OUTSIDER, listId)).isInstanceOf(NotFoundException.class);

		list.markDeleted();
		assertThatThrownBy(() -> service.getList(ALICE, listId))
				.isInstanceOf(NotFoundException.class)
				.hasMessageContaining("List not found");
	}

	@Test
	void householdOfList_shouldReturnHouseholdId_whenVisible() {
		visibleList();

		assertThat(service.householdOfList(ALICE, listId)).isEqualTo(HOUSEHOLD);
	}

	// --- items

	@Test
	void saveItem_shouldCreateFullyPopulatedItemAndPublishEvent_whenNew() {
		visibleList();
		ItemView view = itemView("Milk");
		when(items.findView(itemId)).thenReturn(Optional.of(view));

		ItemView result = service.saveItem(ALICE, listId, itemId, new ItemChange("  Milk ", "  ", " 2 l ", true));

		assertThat(result).isEqualTo(view);
		ArgumentCaptor<Item> saved = ArgumentCaptor.forClass(Item.class);
		verify(items).save(saved.capture());
		assertThat(saved.getValue())
				.extracting("id", "listId", "addedBy", "name", "quantity", "note", "done", "doneBy")
				.containsExactly(itemId, listId, ALICE, "Milk", null, "2 l", true, ALICE);
		verify(events).publishEvent(new ItemSaved(listId, view));
	}

	@Test
	void saveItem_shouldUpdateExistingItemInPlace() {
		visibleList();
		Item existing = new Item(itemId, listId, ALICE);
		when(items.findById(itemId)).thenReturn(Optional.of(existing));
		when(items.findView(itemId)).thenReturn(Optional.of(itemView("Bread")));

		service.saveItem(ALICE, listId, itemId, new ItemChange("Bread", "1", null, false));

		assertThat(existing).extracting("name", "quantity", "note", "done").containsExactly("Bread", "1", null, false);
		verify(items, never()).save(any());
	}

	@Test
	void saveItem_shouldThrowNotFound_whenItemIsDeletedOrInOtherList() {
		visibleList();
		Item deleted = new Item(itemId, listId, ALICE);
		deleted.markDeleted();
		UUID foreignId = UUID.randomUUID();
		when(items.findById(itemId)).thenReturn(Optional.of(deleted));
		when(items.findById(foreignId)).thenReturn(Optional.of(new Item(foreignId, UUID.randomUUID(), ALICE)));
		ItemChange change = new ItemChange("Milk", null, null, false);

		assertThatThrownBy(() -> service.saveItem(ALICE, listId, itemId, change))
				.isInstanceOf(NotFoundException.class)
				.hasMessageContaining("Item not found");
		assertThatThrownBy(() -> service.saveItem(ALICE, listId, foreignId, change))
				.isInstanceOf(NotFoundException.class);
		verifyNoInteractions(events);
	}

	@Test
	void saveItem_shouldThrowNotFound_whenListIsNotVisible() {
		assertThatThrownBy(() -> service.saveItem(ALICE, listId, itemId, new ItemChange("Milk", null, null, false)))
				.isInstanceOf(NotFoundException.class);
		verifyNoInteractions(items);
	}

	@Test
	void deleteItem_shouldSoftDeleteAndPublishEvent() {
		visibleList();
		Item item = new Item(itemId, listId, ALICE);
		when(items.findById(itemId)).thenReturn(Optional.of(item));

		service.deleteItem(ALICE, listId, itemId);

		assertThat(item.isDeleted()).isTrue();
		verify(events).publishEvent(new ItemDeleted(listId, itemId));
	}

	@Test
	void deleteItem_shouldIgnoreItemsOfOtherLists() {
		visibleList();
		Item foreign = new Item(itemId, UUID.randomUUID(), ALICE);
		when(items.findById(itemId)).thenReturn(Optional.of(foreign));

		service.deleteItem(ALICE, listId, itemId);

		assertThat(foreign.isDeleted()).isFalse();
		verifyNoInteractions(events);
	}

	@Test
	void clearDone_shouldPublishEventOnlyWhenSomethingWasCleared() {
		visibleList();
		when(items.softDeleteDone(listId)).thenReturn(2, 0);

		assertThat(service.clearDone(ALICE, listId)).isEqualTo(2);
		assertThat(service.clearDone(ALICE, listId)).isZero();

		verify(events).publishEvent(new ItemsCleared(listId));
	}

	private void notAMember(UUID userId, UUID householdId) {
		doThrow(new NotFoundException("Household not found")).when(householdService).requireMember(userId, householdId);
	}

	private ShoppingList existingList(UUID householdId) {
		ShoppingList list = new ShoppingList(listId, householdId, "Groceries");
		when(lists.findById(listId)).thenReturn(Optional.of(list));
		return list;
	}

	/** A list in {@link #HOUSEHOLD} that Alice is a member of. */
	private ShoppingList visibleList() {
		ShoppingList list = existingList(HOUSEHOLD);
		when(householdService.isMember(ALICE, HOUSEHOLD)).thenReturn(true);
		return list;
	}

	private ListSummary summary(String name) {
		return new ListSummary(listId, name, 0, 0, 1, Instant.now());
	}

	private ItemView itemView(String name) {
		return new ItemView(itemId, listId, name, null, null, false, ALICE, "Alice", null, 1, Instant.now(),
				Instant.now());
	}

}
