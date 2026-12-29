package com.shoppinglist.list;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.Test;

class ItemTest {

	final UUID alice = UUID.randomUUID();

	final UUID bob = UUID.randomUUID();

	final Item item = new Item(UUID.randomUUID(), UUID.randomUUID(), alice);

	@Test
	void setDone_shouldRememberWhoTickedIt() {
		item.setDone(true, bob);

		assertThat(item).extracting("done", "doneBy").containsExactly(true, bob);
	}

	@Test
	void setDone_shouldKeepFirstTicker_whenTickedAgain() {
		item.setDone(true, bob);
		item.setDone(true, alice);

		assertThat(item).extracting("doneBy").isEqualTo(bob);
	}

	@Test
	void setDone_shouldClearTicker_whenUnticked() {
		item.setDone(true, bob);
		item.setDone(false, alice);

		assertThat(item).extracting("done", "doneBy").containsExactly(false, null);
	}

}
