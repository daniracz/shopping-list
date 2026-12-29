package com.shoppinglist.list;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.oauth2.jwt.Jwt;

import com.shoppinglist.list.HouseholdListController.SaveListRequest;
import com.shoppinglist.list.ListController.SaveItemRequest;
import com.shoppinglist.list.ListService.ItemChange;
import com.shoppinglist.user.AppUser;
import com.shoppinglist.user.CurrentUserService;

/** Both list controllers: they resolve the caller from the token and map requests onto {@link ListService}. */
@ExtendWith(MockitoExtension.class)
class ListControllerTest {

	static final UUID ALICE = UUID.randomUUID();

	final Jwt jwt = Jwt.withTokenValue("t").header("alg", "none").subject(ALICE.toString()).build();

	final UUID householdId = UUID.randomUUID();

	final UUID listId = UUID.randomUUID();

	final UUID itemId = UUID.randomUUID();

	@Mock
	ListService listService;

	@Mock
	CurrentUserService currentUserService;

	ListController lists;

	HouseholdListController householdLists;

	@BeforeEach
	void controllers() {
		when(currentUserService.syncFromToken(jwt)).thenReturn(new AppUser(ALICE, "Alice", null));
		lists = new ListController(listService, currentUserService);
		householdLists = new HouseholdListController(listService, currentUserService);
	}

	@Test
	void get_shouldReturnListOfCaller() {
		ListDetail detail = new ListDetail(listId, householdId, "Home", "Groceries", 1, Instant.now(), List.of());
		when(listService.getList(ALICE, listId)).thenReturn(detail);

		assertThat(lists.get(jwt, listId)).isEqualTo(detail);
	}

	@Test
	void saveItem_shouldTreatMissingDoneAsNotDone() {
		lists.saveItem(jwt, listId, itemId, new SaveItemRequest("Milk", "1", "note", null));
		verify(listService).saveItem(ALICE, listId, itemId, new ItemChange("Milk", "1", "note", false));
	}

	@Test
	void saveItem_shouldPassDoneThrough() {
		lists.saveItem(jwt, listId, itemId, new SaveItemRequest("Milk", null, null, true));
		verify(listService).saveItem(ALICE, listId, itemId, new ItemChange("Milk", null, null, true));
	}

	@Test
	void deleteItem_andClearDone_shouldDelegateForCaller() {
		when(listService.clearDone(ALICE, listId)).thenReturn(3);

		lists.deleteItem(jwt, listId, itemId);

		verify(listService).deleteItem(ALICE, listId, itemId);
		assertThat(lists.clearDone(jwt, listId).cleared()).isEqualTo(3);
	}

	@Test
	void householdLists_shouldListSaveAndDeleteForCaller() {
		ListSummary summary = new ListSummary(listId, "Groceries", 0, 0, 1, Instant.now());
		when(listService.listsForHousehold(ALICE, householdId)).thenReturn(List.of(summary));
		when(listService.saveList(ALICE, householdId, listId, "Groceries")).thenReturn(summary);

		assertThat(householdLists.list(jwt, householdId)).containsExactly(summary);
		assertThat(householdLists.save(jwt, householdId, listId, new SaveListRequest("Groceries"))).isEqualTo(summary);
		householdLists.delete(jwt, householdId, listId);

		verify(listService).deleteList(ALICE, householdId, listId);
	}

}
