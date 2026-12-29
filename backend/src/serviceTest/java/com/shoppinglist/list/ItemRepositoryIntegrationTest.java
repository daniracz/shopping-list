package com.shoppinglist.list;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase.Replace;
import org.springframework.dao.DataIntegrityViolationException;

import com.shoppinglist.TestcontainersBase;
import com.shoppinglist.household.Household;
import com.shoppinglist.household.HouseholdRepository;
import com.shoppinglist.user.AppUser;
import com.shoppinglist.user.AppUserRepository;

/** Item views, the bulk soft delete and the schema's constraints; each test is rolled back. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = Replace.NONE)
class ItemRepositoryIntegrationTest extends TestcontainersBase {

	@Autowired
	ItemRepository items;

	@Autowired
	ShoppingListRepository lists;

	@Autowired
	HouseholdRepository households;

	@Autowired
	AppUserRepository users;

	UUID alice;

	UUID listId;

	@BeforeEach
	void list() {
		alice = users.saveAndFlush(new AppUser(UUID.randomUUID(), "Alice", null)).getId();
		UUID household = households.saveAndFlush(new Household("Home", alice)).getId();
		listId = lists.saveAndFlush(new ShoppingList(UUID.randomUUID(), household, "Groceries")).getId();
	}

	@Test
	void findViews_shouldReturnLiveItemsOldestFirstWithAuthorName() {
		Item milk = item(listId, "Milk", false);
		Item bread = item(listId, "Bread", false);
		Item gone = item(listId, "Gone", false);
		gone.markDeleted();
		items.flush();

		assertThat(items.findViews(listId)).extracting(ItemView::id).containsExactly(milk.getId(), bread.getId());
		assertThat(items.findViews(listId)).extracting(ItemView::addedByName).containsOnly("Alice");
	}

	@Test
	void findView_shouldIncludeDeletedItems_andBeEmptyForUnknown() {
		Item gone = item(listId, "Gone", false);
		gone.markDeleted();
		items.flush();

		assertThat(items.findView(gone.getId())).isPresent();
		assertThat(items.findView(UUID.randomUUID())).isEmpty();
	}

	@Test
	void softDeleteDone_shouldOnlyTouchDoneLiveItemsOfThatList() {
		UUID otherList = lists.saveAndFlush(new ShoppingList(UUID.randomUUID(),
				lists.findById(listId).orElseThrow().getHouseholdId(), "Hardware")).getId();
		item(listId, "Milk", true);
		Item open = item(listId, "Eggs", false);
		Item alreadyDeleted = item(listId, "Old", true);
		alreadyDeleted.markDeleted();
		Item elsewhere = item(otherList, "Nails", true);
		items.flush();
		long versionBefore = items.findView(open.getId()).orElseThrow().version();

		assertThat(items.softDeleteDone(listId)).isEqualTo(1);

		assertThat(items.findViews(listId)).extracting(ItemView::id).containsExactly(open.getId());
		assertThat(items.findById(elsewhere.getId())).get().extracting(Item::isDeleted).isEqualTo(false);
		assertThat(items.findView(open.getId()).orElseThrow().version()).isEqualTo(versionBefore);
	}

	@Test
	void versionTrigger_shouldBumpItemVersionOnUpdate() {
		Item milk = item(listId, "Milk", false);
		long inserted = items.findView(milk.getId()).orElseThrow().version();

		milk.setDone(true, alice);
		items.flush();

		assertThat(items.findView(milk.getId()).orElseThrow().version()).isGreaterThan(inserted);
	}

	@Test
	void insert_shouldFail_whenListDoesNotExist() {
		assertThatThrownBy(() -> item(UUID.randomUUID(), "Orphan", false))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	private Item item(UUID list, String name, boolean done) {
		Item item = new Item(UUID.randomUUID(), list, alice);
		item.update(name, null, null);
		item.setDone(done, alice);
		return items.saveAndFlush(item);
	}

}
