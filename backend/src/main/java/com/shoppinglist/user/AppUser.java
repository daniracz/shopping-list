package com.shoppinglist.user;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "app_user")
public class AppUser {

	/** Same value as the Keycloak {@code sub} claim. */
	@Id
	private UUID id;

	@Column(name = "display_name", nullable = false)
	private String displayName;

	private String email;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt = Instant.now();

	protected AppUser() {
	}

	public AppUser(UUID id, String displayName, String email) {
		this.id = id;
		this.displayName = displayName;
		this.email = email;
	}

	public UUID getId() {
		return id;
	}

	public String getDisplayName() {
		return displayName;
	}

	public String getEmail() {
		return email;
	}

	void updateProfile(String displayName, String email) {
		this.displayName = displayName;
		this.email = email;
	}

}
