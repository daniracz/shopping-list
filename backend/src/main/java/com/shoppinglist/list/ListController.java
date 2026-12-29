package com.shoppinglist.list;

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
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.shoppinglist.list.ListService.ItemChange;
import com.shoppinglist.user.CurrentUserService;

@RestController
@RequestMapping("/api/lists/{listId}")
public class ListController {

	private final ListService listService;

	private final CurrentUserService currentUserService;

	public ListController(ListService listService, CurrentUserService currentUserService) {
		this.listService = listService;
		this.currentUserService = currentUserService;
	}

	@GetMapping
	public ListDetail get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID listId) {
		return listService.getList(userId(jwt), listId);
	}

	/** Add, edit, tick or untick in one idempotent call keyed by the client-generated id. */
	@PutMapping("/items/{itemId}")
	public ItemView saveItem(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID listId, @PathVariable UUID itemId,
			@Valid @RequestBody SaveItemRequest request) {
		return listService.saveItem(userId(jwt), listId, itemId,
				new ItemChange(request.name(), request.quantity(), request.note(), Boolean.TRUE.equals(request.done())));
	}

	@DeleteMapping("/items/{itemId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void deleteItem(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID listId, @PathVariable UUID itemId) {
		listService.deleteItem(userId(jwt), listId, itemId);
	}

	@PostMapping("/items/clear-done")
	public ClearDoneResponse clearDone(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID listId) {
		return new ClearDoneResponse(listService.clearDone(userId(jwt), listId));
	}

	private UUID userId(Jwt jwt) {
		return currentUserService.syncFromToken(jwt).getId();
	}

	public record SaveItemRequest(
			@NotBlank @Size(max = 200) String name,
			@Size(max = 50) String quantity,
			@Size(max = 500) String note,
			Boolean done) { // boxed: Jackson 3 rejects a missing primitive, and "done" is optional

	}

	public record ClearDoneResponse(int cleared) {
	}

}
