package com.shoppinglist.list;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

import com.shoppinglist.TestcontainersBase;
import com.shoppinglist.common.NotFoundException;
import com.shoppinglist.household.HouseholdService;
import com.shoppinglist.list.ListEvent.ItemDeleted;
import com.shoppinglist.list.ListEvent.ItemSaved;
import com.shoppinglist.list.ListEvent.ItemsCleared;
import com.shoppinglist.list.ListEvent.ListRenamed;
import com.shoppinglist.list.ListService.ItemChange;
import com.shoppinglist.user.AppUser;
import com.shoppinglist.user.AppUserRepository;

/**
 * {@link ListService} against PostgreSQL: client-generated ids, upserts, soft deletes and the
 * {@code bump_version()} trigger. Not {@code @Transactional}, so each call commits as in production; rows are read
 * back with plain SQL to see exactly what was stored.
 */
@SpringBootTest
@RecordApplicationEvents
class ListServiceIntegrationTest extends TestcontainersBase {

	@Autowired
	ListService service;

	@Autowired
	HouseholdService householdService;

	@Autowired
	AppUserRepository users;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	ApplicationEvents events;

	final UUID alice = UUID.randomUUID();

	final UUID outsider = UUID.randomUUID();

	UUID household;

	@BeforeEach
	void householdOfAlice() {
		users.save(new AppUser(alice, "Alice", null));
		users.save(new AppUser(outsider, "Mallory", null));
		household = householdService.create(alice, "Home").id();
	}

	// --- lists

	@Test
	void saveList_shouldInsertWithClientIdAndTriggerVersion_thenRenameAndBumpVersion() {
		UUID listId = UUID.randomUUID();

		ListSummary created = service.saveList(alice, household, listId, " Groceries ");
		ListSummary renamed = service.saveList(alice, household, listId, "Weekly");

		assertThat(created.id()).isEqualTo(listId);
		assertThat(created.version()).isPositive();
		assertThat(renamed.version()).isGreaterThan(created.version());
		assertThat(renamed.createdAt()).isEqualTo(created.createdAt());
		Map<String, Object> row = jdbc.queryForMap("select * from shopping_list where id = ?", listId);
		assertThat(row).containsEntry("name", "Weekly").containsEntry("household_id", household)
				.containsEntry("deleted", false).containsEntry("version", renamed.version());
		assertThat(events.stream(ListRenamed.class)).containsExactly(new ListRenamed(listId, "Weekly"));
	}

	@Test
	void saveList_shouldPersistNothing_whenCallerIsNotMember() {
		UUID listId = UUID.randomUUID();

		assertThatThrownBy(() -> service.saveList(outsider, household, listId, "Mine"))
				.isInstanceOf(NotFoundException.class);

		assertThat(count("select count(*) from shopping_list where id = ?", listId)).isZero();
	}

	@Test
	void listsForHousehold_shouldCountOpenAndTotalItemsAndHideDeletedLists() {
		UUID groceries = list("Groceries");
		UUID gone = list("Old");
		item(groceries, "Milk", false);
		item(groceries, "Bread", true);
		service.deleteItem(alice, groceries, item(groceries, "Eggs", false));
		service.deleteList(alice, household, gone);

		assertThat(service.listsForHousehold(alice, household)).singleElement().satisfies(summary -> {
			assertThat(summary.id()).isEqualTo(groceries);
			assertThat(summary.openCount()).isEqualTo(1);
			assertThat(summary.totalCount()).isEqualTo(2);
		});
	}

	@Test
	void deleteList_shouldKeepTombstoneAndHideList() {
		UUID listId = list("Groceries");

		service.deleteList(alice, household, listId);

		assertThat(jdbc.queryForObject("select deleted from shopping_list where id = ?", Boolean.class, listId))
				.isTrue();
		assertThatThrownBy(() -> service.getList(alice, listId)).isInstanceOf(NotFoundException.class);
		assertThatThrownBy(() -> service.saveList(alice, household, listId, "Revived"))
				.isInstanceOf(NotFoundException.class);
	}

	@Test
	void getList_shouldThrowNotFound_forOutsider() {
		UUID listId = list("Groceries");

		assertThatThrownBy(() -> service.getList(outsider, listId)).isInstanceOf(NotFoundException.class);
		assertThat(service.getList(alice, listId).householdName()).isEqualTo("Home");
	}

	// --- items

	@Test
	void saveItem_shouldPersistAllFieldsAndPublishSavedView() {
		UUID listId = list("Groceries");
		UUID itemId = UUID.randomUUID();

		ItemView view = service.saveItem(alice, listId, itemId, new ItemChange(" Milk ", " ", " 2 l ", true));

		Map<String, Object> row = jdbc.queryForMap("select * from item where id = ?", itemId);
		assertThat(row).containsEntry("list_id", listId).containsEntry("name", "Milk")
				.containsEntry("quantity", null).containsEntry("note", "2 l").containsEntry("done", true)
				.containsEntry("done_by", alice).containsEntry("added_by", alice).containsEntry("deleted", false)
				.containsEntry("version", view.version());
		assertThat(view.addedByName()).isEqualTo("Alice");
		assertThat(events.stream(ItemSaved.class)).containsExactly(new ItemSaved(listId, view));
	}

	@Test
	void saveItem_shouldUpdateInPlaceAndBumpVersion() {
		UUID listId = list("Groceries");
		UUID itemId = UUID.randomUUID();
		ItemView first = service.saveItem(alice, listId, itemId, new ItemChange("Milk", null, null, true));

		ItemView second = service.saveItem(alice, listId, itemId, new ItemChange("Oat milk", "1", null, false));

		assertThat(second.version()).isGreaterThan(first.version());
		assertThat(second.createdAt()).isEqualTo(first.createdAt());
		assertThat(second.doneBy()).isNull();
		assertThat(count("select count(*) from item where id = ?", itemId)).isEqualTo(1);
		assertThat(jdbc.queryForObject("select name from item where id = ?", String.class, itemId))
				.isEqualTo("Oat milk");
	}

	@Test
	void saveItem_shouldRollBack_whenNameExceedsColumn() {
		UUID listId = list("Groceries");
		UUID itemId = UUID.randomUUID();

		assertThatThrownBy(() -> service.saveItem(alice, listId, itemId, new ItemChange("x".repeat(201), null,
				null, false))).isInstanceOf(DataAccessException.class);

		assertThat(count("select count(*) from item where id = ?", itemId)).isZero();
		assertThat(events.stream(ItemSaved.class)).isEmpty();
	}

	@Test
	void deleteItem_shouldKeepTombstoneThatIsNeverRevived() {
		UUID listId = list("Groceries");
		UUID itemId = item(listId, "Milk", false);

		service.deleteItem(alice, listId, itemId);

		assertThat(jdbc.queryForObject("select deleted from item where id = ?", Boolean.class, itemId)).isTrue();
		assertThat(service.getList(alice, listId).items()).isEmpty();
		assertThatThrownBy(() -> service.saveItem(alice, listId, itemId, new ItemChange("Milk", null, null, false)))
				.isInstanceOf(NotFoundException.class);
		assertThat(events.stream(ItemDeleted.class)).containsExactly(new ItemDeleted(listId, itemId));
	}

	@Test
	void clearDone_shouldSoftDeleteOnlyDoneItemsOfThatList() {
		UUID listId = list("Groceries");
		UUID otherList = list("Hardware");
		item(listId, "Milk", true);
		item(listId, "Bread", true);
		UUID eggs = item(listId, "Eggs", false);
		UUID nails = item(otherList, "Nails", true);

		assertThat(service.clearDone(alice, listId)).isEqualTo(2);
		assertThat(service.clearDone(alice, listId)).isZero();

		assertThat(service.getList(alice, listId).items()).extracting(ItemView::id).containsExactly(eggs);
		assertThat(jdbc.queryForObject("select deleted from item where id = ?", Boolean.class, nails)).isFalse();
		assertThat(count("select count(*) from item where list_id = ? and deleted", listId)).isEqualTo(2);
		assertThat(events.stream(ItemsCleared.class)).hasSize(1);
	}

	private UUID list(String name) {
		UUID id = UUID.randomUUID();
		service.saveList(alice, household, id, name);
		return id;
	}

	private UUID item(UUID listId, String name, boolean done) {
		UUID id = UUID.randomUUID();
		service.saveItem(alice, listId, id, new ItemChange(name, null, null, done));
		return id;
	}

	private long count(String sql, UUID id) {
		return jdbc.queryForObject(sql, Long.class, id);
	}

}
