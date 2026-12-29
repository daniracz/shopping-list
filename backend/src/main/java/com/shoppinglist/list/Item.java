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
@Table(name = "item")
public class Item {

	/** Client-generated, so an item can be added offline and keep its id. */
	@Id
	private UUID id;

	@Column(name = "list_id", nullable = false, updatable = false)
	private UUID listId;

	@Column(nullable = false, length = 200)
	private String name;

	@Column(length = 50)
	private String quantity;

	@Column(length = 500)
	private String note;

	@Column(nullable = false)
	private boolean done;

	@Column(name = "added_by", nullable = false, updatable = false)
	private UUID addedBy;

	@Column(name = "done_by")
	private UUID doneBy;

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

	protected Item() {
	}

	public Item(UUID id, UUID listId, UUID addedBy) {
		this.id = id;
		this.listId = listId;
		this.addedBy = addedBy;
	}

	public UUID getId() {
		return id;
	}

	public UUID getListId() {
		return listId;
	}

	public boolean isDeleted() {
		return deleted;
	}

	void update(String name, String quantity, String note) {
		this.name = name;
		this.quantity = quantity;
		this.note = note;
	}

	/** Remembers who ticked the item; unticking clears it. */
	void setDone(boolean done, UUID userId) {
		if (done && !this.done) {
			this.doneBy = userId;
		}
		else if (!done) {
			this.doneBy = null;
		}
		this.done = done;
	}

	void markDeleted() {
		this.deleted = true;
	}

}
