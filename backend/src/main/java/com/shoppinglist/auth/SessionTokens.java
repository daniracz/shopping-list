package com.shoppinglist.auth;

/** What the frontend keeps after signing in; {@code expiresIn} is the access token's lifetime in seconds. */
public record SessionTokens(String accessToken, String refreshToken, long expiresIn) {
}
