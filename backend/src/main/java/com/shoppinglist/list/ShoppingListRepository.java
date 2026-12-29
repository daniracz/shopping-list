package com.shoppinglist.list;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ShoppingListRepository extends JpaRepository<ShoppingList, UUID> {

	String SUMMARY = """
			select new com.shoppinglist.list.ListSummary(l.id, l.name,
				(select count(i) from Item i where i.listId = l.id and i.deleted = false and i.done = false),
				(select count(i) from Item i where i.listId = l.id and i.deleted = false),
				l.version, l.createdAt)
			from ShoppingList l
			""";

	@Query(SUMMARY + " where l.householdId = :householdId and l.deleted = false order by l.createdAt")
	List<ListSummary> findSummaries(UUID householdId);

	@Query(SUMMARY + " where l.id = :listId")
	Optional<ListSummary> findSummary(UUID listId);

}
