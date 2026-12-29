package com.shoppinglist.household;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Single-use, expiring invitation into a household. */
@Entity
@Table(name = "invite")
public class Invite {

	@Id
	private String token;

	@Column(name = "household_id", nullable = false, updatable = false)
	private UUID householdId;

	@Column(name = "created_by", nullable = false, updatable = false)
	private UUID createdBy;

	@Column(name = "expires_at", nullable = false, updatable = false)
	private Instant expiresAt;

	@Column(name = "used_at")
	private Instant usedAt;

	@Column(name = "used_by")
	private UUID usedBy;

	protected Invite() {
	}

	public Invite(String token, UUID householdId, UUID createdBy, Instant expiresAt) {
		this.token = token;
		this.householdId = householdId;
		this.createdBy = createdBy;
		this.expiresAt = expiresAt;
	}

	public String getToken() {
		return token;
	}

	public UUID getHouseholdId() {
		return householdId;
	}

	public UUID getCreatedBy() {
		return createdBy;
	}

	public Instant getExpiresAt() {
		return expiresAt;
	}

	public boolean isUsed() {
		return usedAt != null;
	}

	public boolean isUsedBy(UUID userId) {
		return userId.equals(usedBy);
	}

	public boolean isExpired(Instant now) {
		return !expiresAt.isAfter(now);
	}

	void markUsed(UUID userId, Instant now) {
		this.usedBy = userId;
		this.usedAt = now;
	}

}
