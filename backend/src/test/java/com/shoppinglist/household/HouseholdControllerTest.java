package com.shoppinglist.household;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import com.jayway.jsonpath.JsonPath;
import com.shoppinglist.TestUser;
import com.shoppinglist.TestcontainersConfiguration;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class HouseholdControllerTest {

	@Autowired
	MockMvc mvc;

	@Autowired
	HouseholdRepository households;

	@Autowired
	InviteRepository invites;

	// Fresh users per test so tests don't share state through the database.
	final TestUser alice = new TestUser("Alice");

	final TestUser bob = new TestUser("Bob");

	final TestUser carol = new TestUser("Carol");

	@Test
	void createsHouseholdWithCreatorAsOwner() throws Exception {
		mvc.perform(post("/api/households").with(alice.token())
				.contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"  Home  \"}"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.name").value("Home"))
				.andExpect(jsonPath("$.myRole").value("OWNER"))
				.andExpect(jsonPath("$.members", hasSize(1)))
				.andExpect(jsonPath("$.members[0].displayName").value("Alice"));

		mvc.perform(get("/api/households").with(alice.token()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$", hasSize(1)))
				.andExpect(jsonPath("$[0].memberCount").value(1));
	}

	@Test
	void rejectsBlankName() throws Exception {
		mvc.perform(post("/api/households").with(alice.token())
				.contentType(MediaType.APPLICATION_JSON).content("{\"name\":\" \"}"))
				.andExpect(status().isBadRequest());
	}

	@Test
	void hidesHouseholdFromNonMembers() throws Exception {
		String id = createHousehold(alice, "Home");

		mvc.perform(get("/api/households/" + id).with(bob.token())).andExpect(status().isNotFound());
		mvc.perform(post("/api/households/" + id + "/invites").with(bob.token())).andExpect(status().isNotFound());
		mvc.perform(delete("/api/households/" + id + "/members/me").with(bob.token()))
				.andExpect(status().isNotFound());
		mvc.perform(get("/api/households").with(bob.token())).andExpect(jsonPath("$", hasSize(0)));
	}

	@Test
	void inviteCanBeRedeemedOnceAndIsIdempotentForTheJoiner() throws Exception {
		String id = createHousehold(alice, "Home");
		String token = createInvite(alice, id);

		mvc.perform(get("/api/invites/" + token).with(bob.token()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.householdName").value("Home"))
				.andExpect(jsonPath("$.invitedBy").value("Alice"))
				.andExpect(jsonPath("$.alreadyMember").value(false));

		mvc.perform(post("/api/invites/" + token + "/accept").with(bob.token()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.myRole").value("MEMBER"))
				.andExpect(jsonPath("$.members", hasSize(2)));

		// Accepting again is harmless for the person who joined...
		mvc.perform(post("/api/invites/" + token + "/accept").with(bob.token())).andExpect(status().isOk());
		mvc.perform(get("/api/invites/" + token).with(bob.token()))
				.andExpect(jsonPath("$.alreadyMember").value(true));

		// ...but the token can't let anyone else in.
		mvc.perform(post("/api/invites/" + token + "/accept").with(carol.token()))
				.andExpect(status().isGone())
				.andExpect(jsonPath("$.detail").value("This invite has already been used"));

		mvc.perform(get("/api/households").with(alice.token())).andExpect(jsonPath("$[0].memberCount").value(2));
	}

	@Test
	void rejectsExpiredInvite() throws Exception {
		String id = createHousehold(alice, "Home");
		String token = "expired-" + UUID.randomUUID();
		invites.save(new Invite(token, UUID.fromString(id), alice.id(), Instant.now().minusSeconds(60)));

		mvc.perform(get("/api/invites/" + token).with(bob.token())).andExpect(status().isGone());
		mvc.perform(post("/api/invites/" + token + "/accept").with(bob.token())).andExpect(status().isGone());
	}

	@Test
	void unknownInviteIsNotFound() throws Exception {
		mvc.perform(get("/api/invites/does-not-exist").with(bob.token())).andExpect(status().isNotFound());
	}

	@Test
	void ownerLeavingHandsOwnershipToLongestStandingMember() throws Exception {
		String id = createHousehold(alice, "Home");
		join(bob, createInvite(alice, id));
		join(carol, createInvite(alice, id));

		mvc.perform(delete("/api/households/" + id + "/members/me").with(alice.token()))
				.andExpect(status().isNoContent());

		mvc.perform(get("/api/households/" + id).with(alice.token())).andExpect(status().isNotFound());
		mvc.perform(get("/api/households/" + id).with(bob.token()))
				.andExpect(jsonPath("$.myRole").value("OWNER"))
				.andExpect(jsonPath("$.members", hasSize(2)));
		mvc.perform(get("/api/households/" + id).with(carol.token()))
				.andExpect(jsonPath("$.myRole").value("MEMBER"));
	}

	@Test
	void lastMemberLeavingDeletesHousehold() throws Exception {
		String id = createHousehold(alice, "Home");

		mvc.perform(delete("/api/households/" + id + "/members/me").with(alice.token()))
				.andExpect(status().isNoContent());

		assertThat(households.existsById(UUID.fromString(id))).isFalse();
	}

	@Test
	void onlyOwnerCanRemoveMembers() throws Exception {
		String id = createHousehold(alice, "Home");
		join(bob, createInvite(alice, id));
		join(carol, createInvite(alice, id));

		mvc.perform(delete("/api/households/" + id + "/members/" + carol.id()).with(bob.token()))
				.andExpect(status().isForbidden());
		mvc.perform(delete("/api/households/" + id + "/members/" + alice.id()).with(alice.token()))
				.andExpect(status().isBadRequest());
		mvc.perform(delete("/api/households/" + id + "/members/" + UUID.randomUUID()).with(alice.token()))
				.andExpect(status().isNotFound());

		mvc.perform(delete("/api/households/" + id + "/members/" + bob.id()).with(alice.token()))
				.andExpect(status().isNoContent());
		mvc.perform(get("/api/households/" + id).with(bob.token())).andExpect(status().isNotFound());
	}

	private String createHousehold(TestUser user, String name) throws Exception {
		String body = mvc.perform(post("/api/households").with(user.token())
				.contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"" + name + "\"}"))
				.andExpect(status().isCreated())
				.andReturn().getResponse().getContentAsString();
		return JsonPath.read(body, "$.id");
	}

	private String createInvite(TestUser user, String householdId) throws Exception {
		String body = mvc.perform(post("/api/households/" + householdId + "/invites").with(user.token()))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.expiresAt").exists())
				.andReturn().getResponse().getContentAsString();
		return JsonPath.read(body, "$.token");
	}

	private void join(TestUser user, String token) throws Exception {
		mvc.perform(post("/api/invites/" + token + "/accept").with(user.token())).andExpect(status().isOk());
	}

}
