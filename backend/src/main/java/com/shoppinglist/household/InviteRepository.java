package com.shoppinglist.household;

import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface InviteRepository extends JpaRepository<Invite, String> {

	/** Row lock so two people redeeming the same single-use token can't both succeed. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select i from Invite i where i.token = :token")
	Optional<Invite> findForUpdate(String token);

}
