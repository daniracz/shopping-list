package com.shoppinglist.list;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface ItemRepository extends JpaRepository<Item, UUID> {

	String VIEW = """
			select new com.shoppinglist.list.ItemView(i.id, i.listId, i.name, i.quantity, i.note, i.done,
				i.addedBy, u.displayName, i.doneBy, i.version, i.createdAt, i.updatedAt)
			from Item i join AppUser u on u.id = i.addedBy
			""";

	@Query(VIEW + " where i.listId = :listId and i.deleted = false order by i.createdAt")
	List<ItemView> findViews(UUID listId);

	@Query(VIEW + " where i.id = :itemId")
	Optional<ItemView> findView(UUID itemId);

	/** Soft delete so the removal reaches other devices through sync; returns how many were cleared. */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update Item i set i.deleted = true where i.listId = :listId and i.done = true and i.deleted = false")
	int softDeleteDone(UUID listId);

}
