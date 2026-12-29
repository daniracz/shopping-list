package com.shoppinglist.live;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import com.jayway.jsonpath.JsonPath;
import com.shoppinglist.TestUser;
import com.shoppinglist.TestcontainersBase;

@Import(LiveListHandlerIntegrationTest.FakeTokens.class)
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
class LiveListHandlerIntegrationTest extends TestcontainersBase {

	@Autowired
	MockMvc mvc;

	@LocalServerPort
	int port;

	final TestUser alice = new TestUser("Alice");

	final TestUser bob = new TestUser("Bob");

	final TestUser outsider = new TestUser("Mallory");

	final StandardWebSocketClient client = new StandardWebSocketClient();

	final List<WebSocketSession> sessions = new ArrayList<>();

	String householdId;

	String listId;

	@BeforeEach
	void householdWithAliceAndBobAndAList() throws Exception {
		String body = mvc.perform(post("/api/households").with(alice.token())
				.contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Home\"}"))
				.andReturn().getResponse().getContentAsString();
		householdId = JsonPath.read(body, "$.id");
		String invite = mvc.perform(post("/api/households/" + householdId + "/invites").with(alice.token()))
				.andReturn().getResponse().getContentAsString();
		mvc.perform(post("/api/invites/" + JsonPath.read(invite, "$.token") + "/accept").with(bob.token()))
				.andExpect(status().isOk());
		listId = createList("Groceries");
	}

	@AfterEach
	void closeSockets() throws Exception {
		for (WebSocketSession session : sessions) {
			if (session.isOpen()) {
				session.close();
			}
		}
	}

	@Test
	void membersSeeEachOthersChangesAsTheyHappen() throws Exception {
		Probe bobsScreen = subscribe(bob, listId);
		String itemId = UUID.randomUUID().toString();

		saveItem(alice, itemId, "{\"name\":\"Milk\",\"quantity\":\"2\"}");
		String added = bobsScreen.next();
		assertThat((String) JsonPath.read(added, "$.type")).isEqualTo("item.saved");
		assertThat((String) JsonPath.read(added, "$.item.name")).isEqualTo("Milk");
		assertThat((String) JsonPath.read(added, "$.item.addedByName")).isEqualTo("Alice");

		saveItem(alice, itemId, "{\"name\":\"Milk\",\"quantity\":\"2\",\"done\":true}");
		assertThat((Boolean) JsonPath.read(bobsScreen.next(), "$.item.done")).isTrue();

		mvc.perform(post("/api/lists/" + listId + "/items/clear-done").with(alice.token())).andExpect(status().isOk());
		assertThat((String) JsonPath.read(bobsScreen.next(), "$.type")).isEqualTo("items.cleared");

		String bread = UUID.randomUUID().toString();
		saveItem(alice, bread, "{\"name\":\"Bread\"}");
		bobsScreen.next();
		mvc.perform(delete("/api/lists/" + listId + "/items/" + bread).with(alice.token()))
				.andExpect(status().isNoContent());
		String deleted = bobsScreen.next();
		assertThat((String) JsonPath.read(deleted, "$.type")).isEqualTo("item.deleted");
		assertThat((String) JsonPath.read(deleted, "$.itemId")).isEqualTo(bread);

		saveList(alice, listId, "Weekly shop");
		String renamed = bobsScreen.next();
		assertThat((String) JsonPath.read(renamed, "$.type")).isEqualTo("list.renamed");
		assertThat((String) JsonPath.read(renamed, "$.name")).isEqualTo("Weekly shop");

		mvc.perform(delete("/api/households/" + householdId + "/lists/" + listId).with(alice.token()))
				.andExpect(status().isNoContent());
		assertThat((String) JsonPath.read(bobsScreen.next(), "$.type")).isEqualTo("list.deleted");
	}

	@Test
	void onlyWatchersOfTheChangedListAreNotified() throws Exception {
		Probe bobsScreen = subscribe(bob, listId);
		String otherList = createList("Hardware store");

		saveItem(alice, otherList, UUID.randomUUID().toString(), "{\"name\":\"Screws\"}");
		saveItem(alice, UUID.randomUUID().toString(), "{\"name\":\"Milk\"}");

		// The first thing Bob hears about is Milk: the Screws change on the other list never reached him.
		assertThat((String) JsonPath.read(bobsScreen.next(), "$.item.name")).isEqualTo("Milk");
	}

	@Test
	void failedWritesAreNotBroadcast() throws Exception {
		Probe bobsScreen = subscribe(bob, listId);

		mvc.perform(put("/api/lists/" + listId + "/items/" + UUID.randomUUID()).with(alice.token())
				.contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"\"}"))
				.andExpect(status().isBadRequest());
		saveItem(alice, UUID.randomUUID().toString(), "{\"name\":\"Milk\"}");

		assertThat((String) JsonPath.read(bobsScreen.next(), "$.item.name")).isEqualTo("Milk");
	}

	@Test
	void rejectsBadMessagesBadTokensAndOutsiders() throws Exception {
		Probe garbage = connect();
		garbage.session.sendMessage(new TextMessage("not json"));
		assertThat(garbage.closeStatus().getCode()).isEqualTo(4000);

		Probe forged = connect();
		forged.session.sendMessage(subscribeMessage("forged-token", listId));
		assertThat(forged.closeStatus().getCode()).isEqualTo(4001);

		Probe snooper = connect();
		snooper.session.sendMessage(subscribeMessage(FakeTokens.tokenFor(outsider), listId));
		assertThat(snooper.closeStatus().getCode()).isEqualTo(4004);
	}

	@Test
	void removedMembersAreDisconnected() throws Exception {
		Probe bobsScreen = subscribe(bob, listId);

		mvc.perform(delete("/api/households/" + householdId + "/members/" + bob.id()).with(alice.token()))
				.andExpect(status().isNoContent());

		assertThat(bobsScreen.closeStatus().getCode()).isEqualTo(4004);
	}

	@Test
	void refusesHandshakesFromOtherOrigins() {
		WebSocketHttpHeaders headers = new WebSocketHttpHeaders();
		headers.setOrigin("https://evil.example");

		assertThatThrownBy(() -> client.execute(new Probe(), headers, liveUri()).get(5, TimeUnit.SECONDS))
				.hasMessageContaining("403");
	}

	private Probe subscribe(TestUser user, String listId) throws Exception {
		Probe probe = connect();
		probe.session.sendMessage(subscribeMessage(FakeTokens.tokenFor(user), listId));
		assertThat((String) JsonPath.read(probe.next(), "$.type")).isEqualTo("subscribed");
		return probe;
	}

	private Probe connect() throws Exception {
		Probe probe = new Probe();
		probe.session = client.execute(probe, new WebSocketHttpHeaders(), liveUri()).get(5, TimeUnit.SECONDS);
		sessions.add(probe.session);
		return probe;
	}

	private URI liveUri() {
		return URI.create("ws://localhost:" + port + "/api/live");
	}

	private static TextMessage subscribeMessage(String token, String listId) {
		return new TextMessage("{\"type\":\"subscribe\",\"token\":\"" + token + "\",\"listId\":\"" + listId + "\"}");
	}

	private String createList(String name) throws Exception {
		String id = UUID.randomUUID().toString();
		saveList(alice, id, name);
		return id;
	}

	private void saveList(TestUser user, String id, String name) throws Exception {
		mvc.perform(put("/api/households/" + householdId + "/lists/" + id).with(user.token())
				.contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"" + name + "\"}"))
				.andExpect(status().isOk());
	}

	private void saveItem(TestUser user, String itemId, String json) throws Exception {
		saveItem(user, listId, itemId, json);
	}

	private void saveItem(TestUser user, String listId, String itemId, String json) throws Exception {
		mvc.perform(put("/api/lists/" + listId + "/items/" + itemId).with(user.token())
				.contentType(MediaType.APPLICATION_JSON).content(json))
				.andExpect(status().isOk());
	}

	/** Collects what one connected client receives. */
	static class Probe extends TextWebSocketHandler {

		final BlockingQueue<String> messages = new LinkedBlockingQueue<>();

		final CompletableFuture<CloseStatus> closed = new CompletableFuture<>();

		WebSocketSession session;

		@Override
		protected void handleTextMessage(WebSocketSession session, TextMessage message) {
			messages.add(message.getPayload());
		}

		@Override
		public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
			closed.complete(status);
		}

		String next() throws InterruptedException {
			String message = messages.poll(5, TimeUnit.SECONDS);
			assertThat(message).as("message within 5s").isNotNull();
			return message;
		}

		CloseStatus closeStatus() throws Exception {
			return closed.get(5, TimeUnit.SECONDS);
		}

	}

	/**
	 * The WebSocket path decodes tokens itself (MockMvc's jwt() shortcut doesn't apply there), so swap in
	 * a decoder that accepts {@code valid:<user id>} without needing Keycloak.
	 */
	@TestConfiguration(proxyBeanMethods = false)
	static class FakeTokens {

		static String tokenFor(TestUser user) {
			return "valid:" + user.id();
		}

		@Bean
		JwtDecoder fakeJwtDecoder() {
			return token -> {
				if (!token.startsWith("valid:")) {
					throw new BadJwtException("Unrecognised test token");
				}
				Instant now = Instant.now();
				return Jwt.withTokenValue(token)
						.header("alg", "none")
						.subject(token.substring("valid:".length()))
						.claim("realm_access", Map.of("roles", List.of("user")))
						.issuedAt(now)
						.expiresAt(now.plusSeconds(300))
						.build();
			};
		}

	}

}
