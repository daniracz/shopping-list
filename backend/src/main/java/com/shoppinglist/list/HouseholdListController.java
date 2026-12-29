package com.shoppinglist.list;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.shoppinglist.user.CurrentUserService;

@RestController
@RequestMapping("/api/households/{householdId}/lists")
public class HouseholdListController {

	private final ListService listService;

	private final CurrentUserService currentUserService;

	public HouseholdListController(ListService listService, CurrentUserService currentUserService) {
		this.listService = listService;
		this.currentUserService = currentUserService;
	}

	@GetMapping
	public List<ListSummary> list(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID householdId) {
		return listService.listsForHousehold(userId(jwt), householdId);
	}

	/** Create-or-rename keyed by the client-generated id; safe to retry. */
	@PutMapping("/{listId}")
	public ListSummary save(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID householdId,
			@PathVariable UUID listId, @Valid @RequestBody SaveListRequest request) {
		return listService.saveList(userId(jwt), householdId, listId, request.name());
	}

	@DeleteMapping("/{listId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID householdId, @PathVariable UUID listId) {
		listService.deleteList(userId(jwt), householdId, listId);
	}

	private UUID userId(Jwt jwt) {
		return currentUserService.syncFromToken(jwt).getId();
	}

	public record SaveListRequest(@NotBlank @Size(max = 100) String name) {
	}

}
