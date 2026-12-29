package com.shoppinglist.list;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;
import com.shoppinglist.TestUser;
import com.shoppinglist.TestcontainersConfiguration;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class ListControllerTest {

	@Autowired
	MockMvc mvc;

	final TestUser alice = new TestUser("Alice");

	final TestUser bob = new TestUser("Bob");

	final TestUser outsider = new TestUser("Mallory");

	String householdId;

	@BeforeEach
	void householdWithAliceAndBob() throws Exception {
		String body = mvc.perform(post("/api/households").with(alice.token())
				.contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Home\"}"))
				.andReturn().getResponse().getContentAsString();
		householdId = JsonPath.read(body, "$.id");
		String invite = mvc.perform(post("/api/households/" + householdId + "/invites").with(alice.token()))
				.andReturn().getResponse().getContentAsString();
		mvc.perform(post("/api/invites/" + JsonPath.read(invite, "$.token") + "/accept").with(bob.token()))
				.andExpect(status().isOk());
	}

	@Test
	void createsRenamesAndDeletesLists() throws Exception {
		UUID listId = UUID.randomUUID();

		saveList(alice, listId, "Groceries").andExpect(status().isOk())
				.andExpect(jsonPath("$.name").value("Groceries"))
				.andExpect(jsonPath("$.openCount").value(0));
		saveList(bob, listId, "Weekly groceries").andExpect(status().isOk())
				.andExpect(jsonPath("$.name").value("Weekly groceries"));

		mvc.perform(get("/api/households/" + householdId + "/lists").with(alice.token()))
				.andExpect(jsonPath("$", hasSize(1)))
				.andExpect(jsonPath("$[0].name").value("Weekly groceries"));

		mvc.perform(delete("/api/households/" + householdId + "/lists/" + listId).with(bob.token()))
				.andExpect(status().isNoContent());
		mvc.perform(get("/api/households/" + householdId + "/lists").with(alice.token()))
				.andExpect(jsonPath("$", hasSize(0)));
		mvc.perform(get("/api/lists/" + listId).with(alice.token())).andExpect(status().isNotFound());
	}

	@Test
	void listsShowWhenTheyWereCreatedAndRenamingKeepsIt() throws Exception {
		Instant before = Instant.now().minusSeconds(1);
		UUID listId = createList("Groceries");

		String summaries = mvc.perform(get("/api/households/" + householdId + "/lists").with(alice.token()))
				.andReturn().getResponse().getContentAsString();
		Instant created = Instant.parse(JsonPath.read(summaries, "$[0].createdAt"));
		assertThat(created).isBetween(before, Instant.now().plusSeconds(1));

		saveList(bob, listId, "Weekly groceries").andExpect(status().isOk());
		String renamed = mvc.perform(get("/api/lists/" + listId).with(alice.token()))
				.andReturn().getResponse().getContentAsString();
		assertThat(Instant.parse(JsonPath.read(renamed, "$.createdAt"))).isEqualTo(created);
	}

	@Test
	void hidesListsFromNonMembers() throws Exception {
		UUID listId = createList("Groceries");

		mvc.perform(get("/api/households/" + householdId + "/lists").with(outsider.token()))
				.andExpect(status().isNotFound());
		saveList(outsider, UUID.randomUUID(), "Sneaky").andExpect(status().isNotFound());
		mvc.perform(get("/api/lists/" + listId).with(outsider.token())).andExpect(status().isNotFound());
		saveItem(outsider, listId, UUID.randomUUID(), "{\"name\":\"Milk\"}").andExpect(status().isNotFound());
		mvc.perform(post("/api/lists/" + listId + "/items/clear-done").with(outsider.token()))
				.andExpect(status().isNotFound());
	}

	@Test
	void membersAddAndTickItemsAndSeeWhoDidIt() throws Exception {
		UUID listId = createList("Groceries");
		UUID milk = UUID.randomUUID();
		UUID bread = UUID.randomUUID();

		saveItem(alice, listId, milk, "{\"name\":\" Milk \",\"quantity\":\"2L\",\"note\":\" \"}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.name").value("Milk"))
				.andExpect(jsonPath("$.quantity").value("2L"))
				.andExpect(jsonPath("$.note").value(nullValue()))
				.andExpect(jsonPath("$.addedByName").value("Alice"));
		saveItem(bob, listId, bread, "{\"name\":\"Bread\"}").andExpect(status().isOk());

		long versionBefore = itemVersion(listId, 0);
		saveItem(bob, listId, milk, "{\"name\":\"Milk\",\"quantity\":\"2L\",\"done\":true}")
				.andExpect(jsonPath("$.done").value(true))
				.andExpect(jsonPath("$.doneBy").value(bob.id().toString()))
				.andExpect(jsonPath("$.addedByName").value("Alice"));
		assertThat(itemVersion(listId, 0)).isGreaterThan(versionBefore);

		mvc.perform(get("/api/lists/" + listId).with(alice.token()))
				.andExpect(jsonPath("$.householdName").value("Home"))
				.andExpect(jsonPath("$.items", hasSize(2)))
				.andExpect(jsonPath("$.items[0].name").value("Milk"))
				.andExpect(jsonPath("$.items[1].addedByName").value("Bob"));
		mvc.perform(get("/api/households/" + householdId + "/lists").with(alice.token()))
				.andExpect(jsonPath("$[0].openCount").value(1))
				.andExpect(jsonPath("$[0].totalCount").value(2));

		saveItem(alice, listId, milk, "{\"name\":\"Milk\",\"done\":false}")
				.andExpect(jsonPath("$.done").value(false))
				.andExpect(jsonPath("$.doneBy").value(nullValue()));
	}

	@Test
	void retryingTheSameSaveDoesNotDuplicate() throws Exception {
		UUID listId = createList("Groceries");
		UUID eggs = UUID.randomUUID();

		saveItem(alice, listId, eggs, "{\"name\":\"Eggs\"}").andExpect(status().isOk());
		saveItem(alice, listId, eggs, "{\"name\":\"Eggs\"}").andExpect(status().isOk());

		mvc.perform(get("/api/lists/" + listId).with(alice.token())).andExpect(jsonPath("$.items", hasSize(1)));
	}

	@Test
	void editsAndDeletesItems() throws Exception {
		UUID listId = createList("Groceries");
		UUID item = UUID.randomUUID();
		saveItem(alice, listId, item, "{\"name\":\"Chese\"}");

		saveItem(bob, listId, item, "{\"name\":\"Cheese\",\"note\":\"the strong one\"}")
				.andExpect(jsonPath("$.name").value("Cheese"))
				.andExpect(jsonPath("$.note").value("the strong one"));

		mvc.perform(delete("/api/lists/" + listId + "/items/" + item).with(bob.token()))
				.andExpect(status().isNoContent());
		mvc.perform(get("/api/lists/" + listId).with(alice.token())).andExpect(jsonPath("$.items", hasSize(0)));

		// A deleted item can't be resurrected by a stale save.
		saveItem(alice, listId, item, "{\"name\":\"Cheese\"}").andExpect(status().isNotFound());
	}

	@Test
	void itemCannotBeMovedToAnotherList() throws Exception {
		UUID groceries = createList("Groceries");
		UUID hardware = createList("Hardware");
		UUID item = UUID.randomUUID();
		saveItem(alice, groceries, item, "{\"name\":\"Milk\"}");

		saveItem(alice, hardware, item, "{\"name\":\"Milk\"}").andExpect(status().isNotFound());
	}

	@Test
	void clearsOnlyBoughtItems() throws Exception {
		UUID listId = createList("Groceries");
		saveItem(alice, listId, UUID.randomUUID(), "{\"name\":\"Milk\",\"done\":true}");
		saveItem(alice, listId, UUID.randomUUID(), "{\"name\":\"Bread\",\"done\":true}");
		saveItem(alice, listId, UUID.randomUUID(), "{\"name\":\"Eggs\"}");

		mvc.perform(post("/api/lists/" + listId + "/items/clear-done").with(bob.token()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.cleared").value(2));

		mvc.perform(get("/api/lists/" + listId).with(alice.token()))
				.andExpect(jsonPath("$.items", hasSize(1)))
				.andExpect(jsonPath("$.items[0].name").value("Eggs"));
	}

	@Test
	void validatesItemInput() throws Exception {
		UUID listId = createList("Groceries");

		saveItem(alice, listId, UUID.randomUUID(), "{\"name\":\"  \"}").andExpect(status().isBadRequest());
		saveItem(alice, listId, UUID.randomUUID(), "{\"name\":\"" + "x".repeat(201) + "\"}")
				.andExpect(status().isBadRequest());
		saveList(alice, UUID.randomUUID(), "").andExpect(status().isBadRequest());
	}

	private UUID createList(String name) throws Exception {
		UUID id = UUID.randomUUID();
		saveList(alice, id, name).andExpect(status().isOk());
		return id;
	}

	private ResultActions saveList(TestUser user, UUID listId, String name) throws Exception {
		return mvc.perform(put("/api/households/" + householdId + "/lists/" + listId).with(user.token())
				.contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"" + name + "\"}"));
	}

	private ResultActions saveItem(TestUser user, UUID listId, UUID itemId, String json) throws Exception {
		return mvc.perform(put("/api/lists/" + listId + "/items/" + itemId).with(user.token())
				.contentType(MediaType.APPLICATION_JSON).content(json));
	}

	private long itemVersion(UUID listId, int index) throws Exception {
		String body = mvc.perform(get("/api/lists/" + listId).with(alice.token()))
				.andReturn().getResponse().getContentAsString();
		return ((Number) JsonPath.read(body, "$.items[" + index + "].version")).longValue();
	}

}
