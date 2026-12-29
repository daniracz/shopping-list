package com.shoppinglist.common;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public class GoneException extends ResponseStatusException {

	public GoneException(String reason) {
		super(HttpStatus.GONE, reason);
	}

}
