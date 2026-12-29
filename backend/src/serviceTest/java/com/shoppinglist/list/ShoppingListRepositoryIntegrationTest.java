package com.shoppinglist.list;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase.Replace;

import com.shoppinglist.TestcontainersBase;
import com.shoppinglist.household.Household;
import com.shoppinglist.household.HouseholdRepository;
import com.shoppinglist.user.AppUser;
import com.shoppinglist.user.AppUserRepository;

/** The summary JPQL queries against PostgreSQL; each test runs in a transaction that is rolled back. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = Replace.NONE)
class ShoppingListRepositoryIntegrationTest extends TestcontainersBase {

	@Autowired
	ShoppingListRepository lists;

	@Autowired
	ItemRepository items;

	@Autowired
	HouseholdRepository households;

	@Autowired
	AppUserRepository users;

	UUID user;

	UUID household;

	@BeforeEach
	void userAndHousehold() {
		user = users.saveAndFlush(new AppUser(UUID.randomUUID(), "Alice", null)).getId();
		household = households.saveAndFlush(new Household("Home", user)).getId();
	}

	@Test
	void findSummaries_shouldListOnlyLiveListsOfTheHouseholdOldestFirst() {
		UUID first = list(household, "First");
		UUID second = list(household, "Second");
		ShoppingList deleted = lists.saveAndFlush(new ShoppingList(UUID.randomUUID(), household, "Deleted"));
		deleted.markDeleted();
		UUID otherHousehold = households.saveAndFlush(new Household("Other", user)).getId();
		list(otherHousehold, "Not here");

		assertThat(lists.findSummaries(household)).extracting(ListSummary::id).containsExactly(first, second);
	}

	@Test
	void findSummaries_shouldCountOpenAndTotalIgnoringDeletedItems() {
		UUID listId = list(household, "Groceries");
		item(listId, false, false);
		item(listId, true, false);
		item(listId, false, true);
		item(listId, true, true);

		assertThat(lists.findSummary(listId)).get().satisfies(summary -> {
			assertThat(summary.openCount()).isEqualTo(1);
			assertThat(summary.totalCount()).isEqualTo(2);
			assertThat(summary.version()).isPositive();
		});
	}

	@Test
	void findSummary_shouldBeEmpty_forUnknownList() {
		assertThat(lists.findSummary(UUID.randomUUID())).isEmpty();
	}

	@Test
	void versionTrigger_shouldAssignIncreasingVersionOnInsertAndUpdate() {
		ShoppingList list = lists.saveAndFlush(new ShoppingList(UUID.randomUUID(), household, "Groceries"));
		long inserted = list.getVersion();

		list.rename("Weekly");
		lists.flush();

		assertThat(inserted).isPositive();
		assertThat(list.getVersion()).isGreaterThan(inserted);
	}

	private UUID list(UUID householdId, String name) {
		return lists.saveAndFlush(new ShoppingList(UUID.randomUUID(), householdId, name)).getId();
	}

	private void item(UUID listId, boolean done, boolean deleted) {
		Item item = new Item(UUID.randomUUID(), listId, user);
		item.update("Thing", null, null);
		item.setDone(done, user);
		if (deleted) {
			item.markDeleted();
		}
		items.saveAndFlush(item);
	}

}
