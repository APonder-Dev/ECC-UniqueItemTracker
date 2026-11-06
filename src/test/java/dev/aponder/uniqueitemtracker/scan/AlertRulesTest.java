package dev.aponder.uniqueitemtracker.scan;

import dev.aponder.uniqueitemtracker.data.ItemDatabase.ItemRecord;
import dev.aponder.uniqueitemtracker.data.ItemDatabase.Sighting;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AlertRulesTest {
	@Test
	void toggleTreatsHashAndCaseAsTheSameEntry() {
		List<String> watchlist = new ArrayList<>();
		assertTrue(AlertRules.toggle(watchlist, "#mlvxfvht"));
		assertEquals(List.of("mlvxfvht"), watchlist);
		assertTrue(AlertRules.isWatching(watchlist, "MLVXFVHT"));
		assertFalse(AlertRules.toggle(watchlist, "MLVXFVHT"));
		assertTrue(watchlist.isEmpty());
		assertFalse(AlertRules.toggle(watchlist, "  "));
	}

	@Test
	void watchesTheItemItsOwnerOrItsHolder() {
		ItemRecord rod = rod();
		Sighting onSteve = new Sighting("equip:Steve", "Equipped", "Steve", "minecraft:overworld", 1, 64, 2);

		assertFalse(AlertRules.watched(List.of(), rod, onSteve, "Me"));
		assertTrue(AlertRules.watched(List.of("MLVXFVHT"), rod, onSteve, "Me"));
		assertTrue(AlertRules.watched(List.of("wazupbutrcup"), rod, onSteve, "Me"));
		assertTrue(AlertRules.watched(List.of("steve"), rod, onSteve, "Me"));
		assertFalse(AlertRules.watched(List.of("Alex"), rod, onSteve, "Me"));
	}

	@Test
	void movingItAroundYourOwnInventoryNeverAlerts() {
		ItemRecord rod = rod();
		Sighting mine = new Sighting("inv:Wazupbutrcup", "Inventory", "Wazupbutrcup", null, null, null, null);
		assertFalse(AlertRules.watched(List.of("MLVXFVHT"), rod, mine, "Wazupbutrcup"));
		Sighting chest = new Sighting("container:Chest", "Container: Chest", null, null, null, null, null);
		assertTrue(AlertRules.watched(List.of("MLVXFVHT"), rod, chest, "Wazupbutrcup"));
	}

	@Test
	void ownerChangeNeedsTwoDifferentKnownNames() {
		assertTrue(AlertRules.ownerChanged("Steve", "Alex"));
		assertFalse(AlertRules.ownerChanged("Steve", "steve"));
		assertFalse(AlertRules.ownerChanged(null, "Alex"));
		assertFalse(AlertRules.ownerChanged("Steve", null));
	}

	private static ItemRecord rod() {
		ItemRecord r = new ItemRecord();
		r.id = "#MLVXFVHT";
		r.shortCode = "MLVXFVHT";
		r.owner = "Wazupbutrcup";
		return r;
	}
}
