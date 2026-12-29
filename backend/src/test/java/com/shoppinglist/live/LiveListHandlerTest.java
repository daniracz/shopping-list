package com.shoppinglist.live;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.MAP;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.PingMessage;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketMessage;
import org.springframework.web.socket.WebSocketSession;

import com.shoppinglist.common.NotFoundException;
import com.shoppinglist.household.MembershipEnded;
import com.shoppinglist.list.ItemView;
import com.shoppinglist.list.ListEvent;
import com.shoppinglist.list.ListEvent.ItemDeleted;
import com.shoppinglist.list.ListEvent.ItemSaved;
import com.shoppinglist.list.ListEvent.ItemsCleared;
import com.shoppinglist.list.ListEvent.ListDeleted;
import com.shoppinglist.list.ListEvent.ListRenamed;
import com.shoppinglist.list.ListService;

import tools.jackson.databind.json.JsonMapper;

/** The subscribe protocol and fan-out, with mocked sockets, token decoder and list service. */
@ExtendWith(MockitoExtension.class)
class LiveListHandlerTest {

	static final UUID ALICE = UUID.randomUUID();

	static final UUID BOB = UUID.randomUUID();

	static final UUID HOUSEHOLD = UUID.randomUUID();

	static final UUID LIST = UUID.randomUUID();

	static final String SUBSCRIBED = "{\"type\":\"subscribed\"}";

	@Mock
	JwtDecoder jwtDecoder;

	@Mock
	ListService listService;

	final JsonMapper json = JsonMapper.builder().build();

	LiveListHandler handler;

	@BeforeEach
	void handler() {
		handler = new LiveListHandler(jwtDecoder, listService, json);
	}

	// --- subscribe

	@Test
	void subscribe_shouldConfirm_whenTokenIsValidAndUserMayReadTheList() throws Exception {
		Client alice = connect();

		subscribe(alice, ALICE, LIST);

		assertThat(alice.texts()).containsExactly(SUBSCRIBED);
		assertThat(alice.closed).isNull();
	}

	@ParameterizedTest
	@ValueSource(strings = { "not json", "{\"type\":\"hello\",\"token\":\"t\",\"listId\":\"%s\"}",
			"{\"type\":\"subscribe\",\"token\":\"t\"}" })
	void subscribe_shouldCloseWithBadMessage_whenMessageIsMalformed(String payload) throws Exception {
		Client client = connect();

		handler.handleTextMessage(client.session, new TextMessage(payload.formatted(LIST)));

		assertThat(client.closed).isEqualTo(LiveListHandler.BAD_MESSAGE);
	}

	@Test
	void subscribe_shouldCloseUnauthorized_whenTokenIsMissing() throws Exception {
		Client client = connect();

		handler.handleTextMessage(client.session, subscribeMessage(" ", LIST));

		assertThat(client.closed).isEqualTo(LiveListHandler.UNAUTHORIZED);
	}

	@Test
	void subscribe_shouldCloseUnauthorized_whenTokenIsRejected() throws Exception {
		when(jwtDecoder.decode("bad")).thenThrow(new BadJwtException("expired"));
		Client client = connect();

		handler.handleTextMessage(client.session, subscribeMessage("bad", LIST));

		assertThat(client.closed).isEqualTo(LiveListHandler.UNAUTHORIZED);
	}

	@Test
	void subscribe_shouldCloseUnauthorized_whenTokenLacksUserRole() throws Exception {
		when(jwtDecoder.decode("no-role")).thenReturn(jwt(ALICE, List.of("admin"), null));
		Client client = connect();

		handler.handleTextMessage(client.session, subscribeMessage("no-role", LIST));

		assertThat(client.closed).isEqualTo(LiveListHandler.UNAUTHORIZED);
	}

	@Test
	void subscribe_shouldCloseNoAccess_whenUserMayNotReadTheList() throws Exception {
		when(jwtDecoder.decode("token")).thenReturn(jwt(ALICE, List.of("user"), null));
		when(listService.householdOfList(ALICE, LIST)).thenThrow(new NotFoundException("List not found"));
		Client client = connect();

		handler.handleTextMessage(client.session, subscribeMessage("token", LIST));

		assertThat(client.closed).isEqualTo(LiveListHandler.NO_ACCESS);
		assertThat(client.sent).isEmpty();
	}

	@Test
	void subscribe_shouldBeIgnored_forUnknownSession() throws Exception {
		Client stranger = new Client("stranger");

		handler.handleTextMessage(stranger.session, subscribeMessage("token", LIST));

		assertThat(stranger.sent).isEmpty();
		assertThat(stranger.closed).isNull();
	}

	// --- fan-out

	static Stream<Arguments> events() {
		UUID itemId = UUID.randomUUID();
		Instant at = Instant.parse("2026-01-01T00:00:00Z");
		ItemView item = new ItemView(itemId, LIST, "Milk", null, null, false, ALICE, "Alice", null, 7, at, at);
		return Stream.of(
				Arguments.of(new ItemSaved(LIST, item), Map.of("type", "item.saved")),
				Arguments.of(new ItemDeleted(LIST, itemId), Map.of("type", "item.deleted", "itemId", itemId.toString())),
				Arguments.of(new ItemsCleared(LIST), Map.of("type", "items.cleared")),
				Arguments.of(new ListRenamed(LIST, "Weekly"), Map.of("type", "list.renamed", "name", "Weekly")),
				Arguments.of(new ListDeleted(LIST), Map.of("type", "list.deleted")));
	}

	@ParameterizedTest
	@MethodSource("events")
	@SuppressWarnings("unchecked")
	void onListEvent_shouldPushEachEventTypeToSubscribers(ListEvent event, Map<String, Object> expected)
			throws Exception {
		Client alice = subscribed(ALICE, LIST);

		handler.onListEvent(event);

		Map<String, Object> pushed = json.readValue(alice.texts().getLast(), Map.class);
		assertThat(pushed).containsAllEntriesOf(expected);
		if (event instanceof ItemSaved) {
			assertThat(pushed.get("item")).asInstanceOf(MAP).containsEntry("name", "Milk").containsEntry("version", 7);
		}
	}

	@Test
	void onListEvent_shouldSkipOtherListsAndUnsubscribedConnections() throws Exception {
		Client otherList = subscribed(ALICE, UUID.randomUUID());
		Client unsubscribed = connect();

		handler.onListEvent(new ListDeleted(LIST));

		assertThat(otherList.texts()).containsExactly(SUBSCRIBED);
		assertThat(unsubscribed.sent).isEmpty();
	}

	@Test
	void onListEvent_shouldCloseUnauthorized_whenTokenHasExpiredSinceSubscribing() throws Exception {
		Client alice = connect();
		when(jwtDecoder.decode("token")).thenReturn(jwt(ALICE, List.of("user"), Instant.now().plusMillis(50)));
		when(listService.householdOfList(ALICE, LIST)).thenReturn(HOUSEHOLD);
		handler.handleTextMessage(alice.session, subscribeMessage("token", LIST));
		Thread.sleep(100);

		handler.onListEvent(new ListDeleted(LIST));

		assertThat(alice.closed).isEqualTo(LiveListHandler.UNAUTHORIZED);
		assertThat(alice.texts()).containsExactly(SUBSCRIBED);
	}

	@Test
	void onListEvent_shouldDropConnection_whenSendingFails() throws Exception {
		Client alice = subscribed(ALICE, LIST);
		doThrow(new IOException("broken pipe")).when(alice.session).sendMessage(any());

		handler.onListEvent(new ListDeleted(LIST));

		assertThat(alice.closed).isEqualTo(CloseStatus.SESSION_NOT_RELIABLE);
	}

	@Test
	void afterConnectionClosed_shouldStopDelivery() throws Exception {
		Client alice = subscribed(ALICE, LIST);

		handler.afterConnectionClosed(alice.session, CloseStatus.NORMAL);
		handler.onListEvent(new ListDeleted(LIST));

		assertThat(alice.texts()).containsExactly(SUBSCRIBED);
	}

	// --- membership and keep-alive

	@Test
	void onMembershipEnded_shouldCloseOnlyThatUsersSocketsInThatHousehold() throws Exception {
		Client alice = subscribed(ALICE, LIST);
		Client bob = subscribed(BOB, LIST);
		Client unsubscribed = connect();

		handler.onMembershipEnded(new MembershipEnded(HOUSEHOLD, BOB));
		handler.onMembershipEnded(new MembershipEnded(UUID.randomUUID(), ALICE));

		assertThat(bob.closed).isEqualTo(LiveListHandler.NO_ACCESS);
		assertThat(alice.closed).isNull();
		assertThat(unsubscribed.closed).isNull();
	}

	@Test
	void onMembershipEnded_shouldForgetConnectionEvenWhenCloseFails() throws Exception {
		Client bob = subscribed(BOB, LIST);
		doThrow(new IOException("already gone")).when(bob.session).close(any());

		handler.onMembershipEnded(new MembershipEnded(HOUSEHOLD, BOB));
		handler.onListEvent(new ListDeleted(LIST));

		assertThat(bob.texts()).containsExactly(SUBSCRIBED);
	}

	@Test
	void keepAlive_shouldPingSubscribedAndRecentConnections() throws Exception {
		Client alice = subscribed(ALICE, LIST);
		Client fresh = connect();

		handler.keepAlive();

		assertThat(alice.sent).last().isInstanceOf(PingMessage.class);
		assertThat(fresh.sent).singleElement().isInstanceOf(PingMessage.class);
	}

	private Client connect() {
		Client client = new Client(UUID.randomUUID().toString());
		handler.afterConnectionEstablished(client.session);
		return client;
	}

	private Client subscribed(UUID userId, UUID listId) throws Exception {
		Client client = connect();
		subscribe(client, userId, listId);
		return client;
	}

	private void subscribe(Client client, UUID userId, UUID listId) throws Exception {
		String token = "token-" + userId;
		lenient().when(jwtDecoder.decode(token)).thenReturn(jwt(userId, List.of("user"), null));
		lenient().when(listService.householdOfList(userId, listId)).thenReturn(HOUSEHOLD);
		handler.handleTextMessage(client.session, subscribeMessage(token, listId));
	}

	private static TextMessage subscribeMessage(String token, UUID listId) {
		return new TextMessage("{\"type\":\"subscribe\",\"token\":\"" + token + "\",\"listId\":\"" + listId + "\"}");
	}

	private static Jwt jwt(UUID userId, List<String> roles, Instant expiresAt) {
		Jwt.Builder builder = Jwt.withTokenValue("t").header("alg", "none").subject(userId.toString())
				.claim("realm_access", Map.of("roles", roles));
		if (expiresAt != null) {
			builder.expiresAt(expiresAt);
		}
		return builder.build();
	}

	/** A mocked socket that records what the handler sends and how it closes it. */
	static final class Client {

		final WebSocketSession session = mock(WebSocketSession.class);

		final List<WebSocketMessage<?>> sent = new ArrayList<>();

		CloseStatus closed;

		Client(String id) {
			lenient().when(session.getId()).thenReturn(id);
			lenient().when(session.isOpen()).thenReturn(true);
			try {
				lenient().doAnswer(call -> sent.add(call.getArgument(0))).when(session).sendMessage(any());
				lenient().doAnswer(call -> closed = call.getArgument(0)).when(session).close(any());
			}
			catch (IOException ex) {
				throw new IllegalStateException(ex);
			}
		}

		List<String> texts() {
			return sent.stream().filter(TextMessage.class::isInstance).map(m -> ((TextMessage) m).getPayload())
					.toList();
		}

	}

}
