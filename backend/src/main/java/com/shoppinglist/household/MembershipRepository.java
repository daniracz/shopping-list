package com.shoppinglist.household;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface MembershipRepository extends JpaRepository<Membership, Membership.Id> {

	@Query("""
			select new com.shoppinglist.household.MemberView(u.id, u.displayName, m.role, m.joinedAt)
			from Membership m join AppUser u on u.id = m.id.userId
			where m.id.householdId = :householdId
			order by m.joinedAt
			""")
	List<MemberView> findMemberViews(UUID householdId);

	@Query("select m from Membership m where m.id.householdId = :householdId order by m.joinedAt")
	List<Membership> findByHouseholdOrderByJoinedAt(UUID householdId);

}
