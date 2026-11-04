package dev.aponder.uniqueitemtracker.scan;

import dev.aponder.uniqueitemtracker.data.ItemDatabase;
import dev.aponder.uniqueitemtracker.data.ItemDatabase.ItemInfo;
import dev.aponder.uniqueitemtracker.data.ItemDatabase.ItemRecord;
import dev.aponder.uniqueitemtracker.data.ItemDatabase.Observation;
import dev.aponder.uniqueitemtracker.data.ItemDatabase.Sighting;
import dev.aponder.uniqueitemtracker.parse.ItemIdParser;
import dev.aponder.uniqueitemtracker.parse.ItemIdParser.ParsedId;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class StrayAlertsTest {
	private static final List<String> MYTHIC_PICK_LORE = List.of(
			"#LWZOZGBW Item Unique ID",
			"Wazupbutrcup",
			"108a587b-8fc0-4bb2-865a-427e1ab99aad",
			"(MAGIC) III",
			"(MYTHIC) III",
			"**The exclusive Mythic Pick!**",
			"\"Among the rarest of tools!\"");

	@Test
	void alertsWhenYourItemTurnsUpElsewhere() {
		ItemDatabase db = ItemDatabase.load(null);
		ParsedId pick = ItemIdParser.parse(MYTHIC_PICK_LORE, null);
		ItemInfo info = new ItemInfo("*Mythic Pick*", "minecraft:netherite_pickaxe", MYTHIC_PICK_LORE, List.of());
		long t = 1_000_000;
		db.observe(pick, info, inv("Wazupbutrcup"), "s", t);
		ItemRecord r = db.get(pick.id());

		Sighting onSteve = new Sighting("equip:Steve", "Equipped", "Steve", "minecraft:overworld", 10, 64, 20);
		assertEquals(Observation.NEW_PLACE, db.observeDetailed(pick, info, onSteve, "s", t + 60_000));
		assertEquals("Equipped (Steve) @ 10 64 20 overworld", StrayAlerts.check(r, onSteve, "Wazupbutrcup", t + 60_000));
		// Same place again: no new sighting, so the scanner doesn't re-check.
		assertEquals(Observation.SAME_PLACE, db.observeDetailed(pick, info,
				new Sighting("equip:Steve", "Equipped", "Steve", "minecraft:overworld", 11, 64, 20), "s", t + 62_000));
	}

	@Test
	void noAlertForOwnDropsChestsOrOtherPeoplesItems() {
		ItemDatabase db = ItemDatabase.load(null);
		ParsedId pick = ItemIdParser.parse(MYTHIC_PICK_LORE, null);
		ItemInfo info = new ItemInfo("*Mythic Pick*", "minecraft:netherite_pickaxe", MYTHIC_PICK_LORE, List.of());
		long t = 1_000_000;
		db.observe(pick, info, inv("Wazupbutrcup"), "s", t);
		ItemRecord r = db.get(pick.id());

		// Dropped it yourself a moment ago.
		Sighting ground = new Sighting("ground:o:1,2,3", "On ground", null, "minecraft:overworld", 1, 2, 3);
		db.observe(pick, info, ground, "s", t + 2_000);
		assertNull(StrayAlerts.check(r, ground, "Wazupbutrcup", t + 2_000));
		// ...but on the ground long after it left your inventory is suspicious.
		Sighting laterGround = new Sighting("ground:o:50,2,3", "On ground", null, "minecraft:overworld", 50, 2, 3);
		db.observe(pick, info, laterGround, "s", t + 600_000);
		assertEquals("On ground @ 50 2 3 overworld", StrayAlerts.check(r, laterGround, "Wazupbutrcup", t + 600_000));

		// Chests are never alerted on.
		Sighting chest = new Sighting("container:o:5,5,5:Chest", "Container: Chest", null, "minecraft:overworld", 5, 5, 5);
		db.observe(pick, info, chest, "s", t + 700_000);
		assertNull(StrayAlerts.check(r, chest, "Wazupbutrcup", t + 700_000));

		// An item that was never in your inventory isn't yours to worry about.
		List<String> sword = List.of("#SW0RD123 Item Unique ID", "Steve");
		ParsedId swordId = ItemIdParser.parse(sword, null);
		Sighting onSteve = new Sighting("equip:Steve", "Equipped", "Steve", null, 0, 0, 0);
		db.observe(swordId, new ItemInfo("Sword", "minecraft:diamond_sword", sword, List.of()), onSteve, "s", t);
		assertNull(StrayAlerts.check(db.get(swordId.id()), onSteve, "Wazupbutrcup", t));
	}

	@Test
	void driftingDroppedItemDoesNotAlertButFarMoveDoes() {
		ItemDatabase db = ItemDatabase.load(null);
		ParsedId pick = ItemIdParser.parse(MYTHIC_PICK_LORE, null);
		ItemInfo info = new ItemInfo("*Mythic Pick*", "minecraft:netherite_pickaxe", MYTHIC_PICK_LORE, List.of());
		long t = 1_000_000;
		db.observe(pick, info, inv("Wazupbutrcup"), "s", t);
		db.observe(pick, info, new Sighting("ground:o:0,64,0", "On ground", null, "minecraft:overworld", 0, 64, 0), "s", t + 1_000);
		ItemRecord r = db.get(pick.id());

		Sighting drifted = new Sighting("ground:o:2,63,1", "On ground", null, "minecraft:overworld", 2, 63, 1);
		db.observe(pick, info, drifted, "s", t + 120_000);
		assertNull(StrayAlerts.check(r, drifted, "Wazupbutrcup", t + 120_000));

		Sighting farAway = new Sighting("ground:o:300,70,-40", "On ground", null, "minecraft:overworld", 300, 70, -40);
		db.observe(pick, info, farAway, "s", t + 240_000);
		assertEquals("On ground @ 300 70 -40 overworld", StrayAlerts.check(r, farAway, "Wazupbutrcup", t + 240_000));
	}

	private static Sighting inv(String name) {
		return new Sighting("inv:" + name, "Inventory", name, null, null, null, null);
	}
}
