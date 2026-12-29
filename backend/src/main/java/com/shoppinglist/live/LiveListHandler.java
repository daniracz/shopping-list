package com.shoppinglist.live;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.PingMessage;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import com.shoppinglist.common.NotFoundException;
import com.shoppinglist.config.SecurityConfig;
import com.shoppinglist.household.MembershipEnded;
import com.shoppinglist.list.ListEvent;
import com.shoppinglist.list.ListEvent.ItemDeleted;
import com.shoppinglist.list.ListEvent.ItemSaved;
import com.shoppinglist.list.ListEvent.ItemsCleared;
import com.shoppinglist.list.ListEvent.ListDeleted;
import com.shoppinglist.list.ListEvent.ListRenamed;
import com.shoppinglist.list.ListService;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Pushes committed list changes to every client that has the list open.
 *
 * <p>Protocol: the client opens {@code /api/live} and sends
 * {@code {"type":"subscribe","token":"<access token>","listId":"<uuid>"}}. The server answers
 * {@code {"type":"subscribed"}} and from then on sends {@code item.saved}, {@code item.deleted},
 * {@code items.cleared}, {@code list.renamed} and {@code list.deleted} messages. Writes still go
 * through the REST API. Close codes: 4000 bad message, 4001 missing/invalid/expired token (reconnect
 * with a fresh one), 4004 no access to the list (don't reconnect).
 *
 * <p>Connections live in this instance's memory, so every backend instance only reaches its own
 * clients; running several instances needs a shared fan-out (e.g. Postgres LISTEN/NOTIFY).
 */
@Component
public class LiveListHandler extends TextWebSocketHandler {

	static final CloseStatus BAD_MESSAGE = new CloseStatus(4000, "Bad message");

	static final CloseStatus UNAUTHORIZED = new CloseStatus(4001, "Unauthorized");

	static final CloseStatus NO_ACCESS = new CloseStatus(4004, "List not found");

	private static final Duration SUBSCRIBE_TIMEOUT = Duration.ofSeconds(10);

	private static final SimpleGrantedAuthority USER_ROLE = new SimpleGrantedAuthority("ROLE_user");

	private static final Logger log = LoggerFactory.getLogger(LiveListHandler.class);

	private final JwtDecoder jwtDecoder;

	private final ListService listService;

	private final JsonMapper json;

	/** Every open connection by session id; {@code subscription} stays null until it subscribes. */
	private final Map<String, Connection> connections = new ConcurrentHashMap<>();

	public LiveListHandler(JwtDecoder jwtDecoder, ListService listService, JsonMapper json) {
		this.jwtDecoder = jwtDecoder;
		this.listService = listService;
		this.json = json;
	}

	@Override
	public void afterConnectionEstablished(WebSocketSession session) {
		// Events are sent from request threads and the keep-alive task at once; the decorator serialises them.
		connections.put(session.getId(),
				new Connection(new ConcurrentWebSocketSessionDecorator(session, 5_000, 64 * 1024), Instant.now()));
	}

	@Override
	public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
		connections.remove(session.getId());
	}

	@Override
	protected void handleTextMessage(WebSocketSession session, TextMessage message) {
		Connection connection = connections.get(session.getId());
		if (connection == null) {
			return;
		}
		SubscribeMessage subscribe;
		try {
			subscribe = json.readValue(message.getPayload(), SubscribeMessage.class);
		}
		catch (JacksonException ex) {
			close(connection, BAD_MESSAGE);
			return;
		}
		if (!"subscribe".equals(subscribe.type()) || subscribe.listId() == null) {
			close(connection, BAD_MESSAGE);
			return;
		}

		Jwt jwt = authenticate(subscribe.token());
		if (jwt == null) {
			close(connection, UNAUTHORIZED);
			return;
		}
		UUID userId = UUID.fromString(jwt.getSubject());
		try {
			UUID householdId = listService.householdOfList(userId, subscribe.listId());
			connection.subscription = new Subscription(userId, subscribe.listId(), householdId, jwt.getExpiresAt());
		}
		catch (NotFoundException ex) {
			close(connection, NO_ACCESS);
			return;
		}
		send(connection, new TextMessage("{\"type\":\"subscribed\"}"));
	}

	/** Same validation as the REST API (signature, issuer, audience, expiry) plus the {@code user} realm role. */
	private Jwt authenticate(String token) {
		if (token == null || token.isBlank()) {
			return null;
		}
		try {
			Jwt jwt = jwtDecoder.decode(token);
			return SecurityConfig.realmRoles(jwt).contains(USER_ROLE) ? jwt : null;
		}
		catch (JwtException ex) {
			return null;
		}
	}

	@TransactionalEventListener
	public void onListEvent(ListEvent event) {
		Map<String, Object> message = switch (event) {
			case ItemSaved e -> Map.of("type", "item.saved", "item", e.item());
			case ItemDeleted e -> Map.of("type", "item.deleted", "itemId", e.itemId());
			case ItemsCleared e -> Map.of("type", "items.cleared");
			case ListRenamed e -> Map.of("type", "list.renamed", "name", e.name());
			case ListDeleted e -> Map.of("type", "list.deleted");
		};
		TextMessage payload = new TextMessage(json.writeValueAsString(message));
		Instant now = Instant.now();
		for (Connection connection : connections.values()) {
			Subscription subscription = connection.subscription;
			if (subscription == null || !subscription.listId().equals(event.listId())) {
				continue;
			}
			if (subscription.isExpired(now)) {
				// The client reconnects with its renewed token and reloads, so it still gets this change.
				close(connection, UNAUTHORIZED);
			}
			else {
				send(connection, payload);
			}
		}
	}

	@TransactionalEventListener
	public void onMembershipEnded(MembershipEnded event) {
		for (Connection connection : connections.values()) {
			Subscription subscription = connection.subscription;
			if (subscription != null && subscription.userId().equals(event.userId())
					&& subscription.householdId().equals(event.householdId())) {
				close(connection, NO_ACCESS);
			}
		}
	}

	/** Pings keep proxies from dropping idle sockets; connections that never subscribe are dropped. */
	@Scheduled(fixedDelay = 25, timeUnit = TimeUnit.SECONDS)
	void keepAlive() {
		Instant subscribeDeadline = Instant.now().minus(SUBSCRIBE_TIMEOUT);
		for (Connection connection : connections.values()) {
			if (connection.subscription == null && connection.openedAt.isBefore(subscribeDeadline)) {
				close(connection, UNAUTHORIZED);
			}
			else {
				send(connection, new PingMessage());
			}
		}
	}

	private void send(Connection connection, WebSocketMessage<?> message) {
		try {
			connection.session.sendMessage(message);
		}
		catch (IOException | IllegalStateException ex) {
			log.debug("Dropping live connection {}: {}", connection.session.getId(), ex.getMessage());
			close(connection, CloseStatus.SESSION_NOT_RELIABLE);
		}
	}

	private void close(Connection connection, CloseStatus status) {
		connections.remove(connection.session.getId());
		try {
			connection.session.close(status);
		}
		catch (IOException ex) {
			log.debug("Closing live connection {} failed: {}", connection.session.getId(), ex.getMessage());
		}
	}

	record SubscribeMessage(String type, String token, UUID listId) {
	}

	private record Subscription(UUID userId, UUID listId, UUID householdId, Instant expiresAt) {

		boolean isExpired(Instant now) {
			return expiresAt != null && !expiresAt.isAfter(now);
		}

	}

	private static final class Connection {

		final WebSocketSession session;

		final Instant openedAt;

		volatile Subscription subscription;

		Connection(WebSocketSession session, Instant openedAt) {
			this.session = session;
			this.openedAt = openedAt;
		}

	}

}
