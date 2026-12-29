package com.shoppinglist.household;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface HouseholdRepository extends JpaRepository<Household, UUID> {

	@Query("""
			select new com.shoppinglist.household.HouseholdSummary(
				h.id, h.name, m.role,
				(select count(m2) from Membership m2 where m2.id.householdId = h.id))
			from Membership m join Household h on h.id = m.id.householdId
			where m.id.userId = :userId
			order by lower(h.name)
			""")
	List<HouseholdSummary> findSummariesForUser(UUID userId);

}
