package com.shoppinglist.household;

import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

@Entity
@Table(name = "membership")
public class Membership {

	public enum Role {
		OWNER, MEMBER
	}

	@Embeddable
	public record Id(
			@Column(name = "household_id") UUID householdId,
			@Column(name = "user_id") UUID userId) implements Serializable {
	}

	@EmbeddedId
	private Id id;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private Role role;

	@Column(name = "joined_at", nullable = false, updatable = false)
	private Instant joinedAt = Instant.now();

	protected Membership() {
	}

	public Membership(UUID householdId, UUID userId, Role role) {
		this.id = new Id(householdId, userId);
		this.role = role;
	}

	public UUID getHouseholdId() {
		return id.householdId();
	}

	public UUID getUserId() {
		return id.userId();
	}

	public Role getRole() {
		return role;
	}

	public boolean isOwner() {
		return role == Role.OWNER;
	}

	void promoteToOwner() {
		this.role = Role.OWNER;
	}

}
