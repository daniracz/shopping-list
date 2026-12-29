package com.shoppinglist.list;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.Generated;
import org.hibernate.generator.EventType;

@Entity
@Table(name = "shopping_list")
public class ShoppingList {

	/** Client-generated, so a list can be created offline and keep its id. */
	@Id
	private UUID id;

	@Column(name = "household_id", nullable = false, updatable = false)
	private UUID householdId;

	@Column(nullable = false, length = 100)
	private String name;

	@Column(nullable = false)
	private boolean deleted;

	/** Global change counter, assigned by the bump_version() trigger on every write. */
	@Generated(event = { EventType.INSERT, EventType.UPDATE })
	@Column(insertable = false, updatable = false)
	private long version;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt = Instant.now();

	@Generated(event = { EventType.INSERT, EventType.UPDATE })
	@Column(name = "updated_at", insertable = false, updatable = false)
	private Instant updatedAt;

	protected ShoppingList() {
	}

	public ShoppingList(UUID id, UUID householdId, String name) {
		this.id = id;
		this.householdId = householdId;
		this.name = name;
	}

	public UUID getId() {
		return id;
	}

	public UUID getHouseholdId() {
		return householdId;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public String getName() {
		return name;
	}

	public boolean isDeleted() {
		return deleted;
	}

	public long getVersion() {
		return version;
	}

	void rename(String name) {
		this.name = name;
	}

	void markDeleted() {
		this.deleted = true;
	}

}
