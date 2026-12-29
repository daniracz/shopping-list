package com.shoppinglist.live;

import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

@Configuration
@EnableWebSocket
@EnableScheduling // for LiveListHandler's keep-alive pings
public class WebSocketConfig implements WebSocketConfigurer {

	private final LiveListHandler liveListHandler;

	private final List<String> allowedOrigins;

	public WebSocketConfig(LiveListHandler liveListHandler,
			@Value("${app.cors.allowed-origins}") List<String> allowedOrigins) {
		this.liveListHandler = liveListHandler;
		this.allowedOrigins = allowedOrigins;
	}

	@Override
	public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
		// Same origins as CORS: WebSockets aren't covered by CORS, so the handshake checks Origin itself.
		registry.addHandler(liveListHandler, "/api/live").setAllowedOrigins(allowedOrigins.toArray(String[]::new));
	}

}
