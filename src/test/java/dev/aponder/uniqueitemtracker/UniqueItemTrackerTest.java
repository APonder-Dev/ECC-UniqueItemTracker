package dev.aponder.uniqueitemtracker;

import dev.aponder.uniqueitemtracker.ItemDatabase.ItemInfo;
import dev.aponder.uniqueitemtracker.ItemDatabase.ItemRecord;
import dev.aponder.uniqueitemtracker.ItemDatabase.Sighting;
import dev.aponder.uniqueitemtracker.ItemIdParser.ParsedId;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UniqueItemTrackerTest {
	private static final List<String> MYTHIC_PICK_LORE = List.of(
			"#LWZOZGBW Item Unique ID",
			"Wazupbutrcup",
			"108a587b-8fc0-4bb2-865a-427e1ab99aad",
			"(MAGIC) III",
			"(MYTHIC) III",
			"**The exclusive Mythic Pick!**",
			"\"Among the rarest of tools!\"");

	@Test
	void parsesServerLoreFormat() {
		ParsedId id = ItemIdParser.parse(MYTHIC_PICK_LORE, null);
		assertEquals("#LWZOZGBW", id.id());
		assertEquals("LWZOZGBW", id.shortCode());
		assertEquals("Wazupbutrcup", id.owner());
		assertEquals("108a587b-8fc0-4bb2-865a-427e1ab99aad", id.ownerUuid());
		assertEquals("lore", id.source());
	}

	@Test
	void stripsFormattingCodes() {
		ParsedId id = ItemIdParser.parse(List.of("§d#LWZOZGBW §5Item Unique ID", "§dWazupbutrcup", "§d108A587B-8FC0-4BB2-865A-427E1AB99AAD"), null);
		assertEquals("#LWZOZGBW", id.id());
		assertEquals("108a587b-8fc0-4bb2-865a-427e1ab99aad", id.ownerUuid());
	}

	@Test
	void shortCodeAloneIsEnough() {
		ParsedId id = ItemIdParser.parse(List.of("Item Unique ID: ab12cd34"), null);
		assertEquals("#AB12CD34", id.id());
		assertEquals("AB12CD34", id.shortCode());
	}

	@Test
	void ordinaryItemsHaveNoId() {
		assertNull(ItemIdParser.parse(List.of("A shiny rock", "Sell price: $5"), null));
		assertNull(ItemIdParser.parse(List.of(), "{display:1b}"));
	}

	@Test
	void customDataFallbackNeedsIdLikeKey() {
		assertEquals("108a587b-8fc0-4bb2-865a-427e1ab99aad", ItemIdParser.parse(List.of(),
				"{PublicBukkitValues:{\"uniqueitems:unique_id\":\"108a587b-8fc0-4bb2-865a-427e1ab99aad\"}}").id());
		assertEquals("00000001-0000-0002-0000-000300000004", ItemIdParser.parseCustomData("{ItemUUID:[I; 1, 2, 3, 4]}"));
		// Random UUIDs under unrelated keys (e.g. anti-stack tags on GUI buttons) are ignored.
		assertNull(ItemIdParser.parseCustomData("{nonce:\"108a587b-8fc0-4bb2-865a-427e1ab99aad\"}"));
	}

	@Test
	void categorisesItems() {
		assertEquals("Tool", ItemIdParser.category("minecraft:netherite_pickaxe"));
		assertEquals("Tool", ItemIdParser.category("minecraft:diamond_axe"));
		assertEquals("Weapon", ItemIdParser.category("minecraft:netherite_sword"));
		assertEquals("Weapon", ItemIdParser.category("minecraft:mace"));
		assertEquals("Armour", ItemIdParser.category("minecraft:diamond_chestplate"));
		assertEquals("Armour", ItemIdParser.category("minecraft:elytra"));
		assertEquals("Item", ItemIdParser.category("minecraft:totem_of_undying"));
	}

	@Test
	void mergesRepeatSightingsAndTracksHolderChanges() {
		ItemDatabase db = ItemDatabase.load(null);
		ParsedId id = ItemIdParser.parse(MYTHIC_PICK_LORE, null);
		ItemInfo info = new ItemInfo("*Mythic Pick*", "minecraft:netherite_pickaxe", MYTHIC_PICK_LORE, List.of("Fortune IV"));

		assertTrue(db.observe(id, info, inv("Wazupbutrcup"), "play.ecocitycraft.com", 1_000));
		assertFalse(db.observe(id, info, inv("Wazupbutrcup"), "play.ecocitycraft.com", 2_000));
		assertFalse(db.observe(id, info, new Sighting("equip:Steve", "Equipped", "Steve", "minecraft:overworld", 1, 64, 2), "play.ecocitycraft.com", 3_000));

		ItemRecord r = db.get(id.id());
		assertEquals("Tool", r.category);
		assertEquals(2, r.sightings.size());
		assertEquals(2_000, r.sightings.getFirst().last);
		assertEquals("Steve", r.lastSighting().holder);
		assertEquals(1_000, r.firstSeen);
		assertEquals(3_000, r.lastSeen);
	}

	@Test
	void keepsFirstSightingWhenHistoryIsCapped() {
		ItemDatabase db = ItemDatabase.load(null);
		ParsedId id = ItemIdParser.parse(MYTHIC_PICK_LORE, null);
		ItemInfo info = new ItemInfo("*Mythic Pick*", "minecraft:netherite_pickaxe", MYTHIC_PICK_LORE, List.of());
		for (int i = 0; i < ItemDatabase.MAX_SIGHTINGS + 10; i++) {
			db.observe(id, info, inv("player" + i), "server", i);
		}
		ItemRecord r = db.get(id.id());
		assertEquals(ItemDatabase.MAX_SIGHTINGS, r.sightings.size());
		assertEquals("player0", r.sightings.getFirst().holder);
	}

	@Test
	void searchAndFind() {
		ItemDatabase db = ItemDatabase.load(null);
		ParsedId id = ItemIdParser.parse(MYTHIC_PICK_LORE, null);
		db.observe(id, new ItemInfo("*Mythic Pick*", "minecraft:netherite_pickaxe", MYTHIC_PICK_LORE, List.of("Efficiency VII")),
				inv("Wazupbutrcup"), "server", 1);

		assertEquals(1, db.find("#lwzozgbw").size());
		assertEquals(1, db.find("LWZOZGBW").size());
		assertEquals(1, db.search("108a587b").size());
		assertEquals(1, db.search("mythic").size());
		assertEquals(1, db.search("efficiency vii").size());
		assertEquals(1, db.search("wazup").size());
		assertEquals(0, db.search("sword").size());
	}

	@Test
	void itemsSharingOwnerUuidStaySeparate() {
		// Every item a player owns shows their UUID; only the #code tells items apart.
		List<String> bonemeal = List.of("#MD16A8IL Item Unique ID", "Wazupbutrcup", "108a587b-8fc0-4bb2-865a-427e1ab99aad", "(BOOST) III");
		List<String> ironOre = List.of("#MF73246G Item Unique ID", "Wazupbutrcup", "108a587b-8fc0-4bb2-865a-427e1ab99aad");
		ItemDatabase db = ItemDatabase.load(null);
		assertTrue(db.observe(ItemIdParser.parse(MYTHIC_PICK_LORE, null), new ItemInfo("*Mythic Pick*", "minecraft:netherite_pickaxe", MYTHIC_PICK_LORE, List.of()), inv("Wazupbutrcup"), "s", 1));
		assertTrue(db.observe(ItemIdParser.parse(bonemeal, null), new ItemInfo("Boosted Bonemeal", "minecraft:bone_meal", bonemeal, List.of()), inv("Wazupbutrcup"), "s", 2));
		assertTrue(db.observe(ItemIdParser.parse(ironOre, null), new ItemInfo("Boosted Iron Ore", "minecraft:iron_ore", ironOre, List.of()), inv("Wazupbutrcup"), "s", 3));

		assertEquals(3, db.size());
		assertEquals("Boosted Bonemeal", db.get("#MD16A8IL").name);
		assertEquals("Boosted Iron Ore", db.get("#MF73246G").name);
		assertEquals(3, db.search("wazupbutrcup").size());
	}

	@Test
	void uuidOnlyItemsAreKeyedByTheirLoreNotTheOwnerUuid() {
		ParsedId a = ItemIdParser.parse(List.of("Item Unique ID", "Steve", "00000000-0000-0000-0000-000000000001", "Gift A"), null);
		ParsedId b = ItemIdParser.parse(List.of("Item Unique ID", "Steve", "00000000-0000-0000-0000-000000000001", "Gift B"), null);
		assertTrue(a.id().startsWith("U-"));
		assertFalse(a.id().equals(b.id()));
		assertNull(a.shortCode());
		assertEquals("Steve", a.owner());
		assertEquals("00000000-0000-0000-0000-000000000001", a.ownerUuid());
	}

	private static List<String> crystalLore(String mission, String date, String time) {
		return List.of(
				"Official Mission Completion Certificate!",
				"Mission: " + mission,
				"Acquired by: Wazupbutrcup",
				"108a587b-8fc0-4bb2-865a-427e1ab99aad",
				"Date: " + date + " Time: " + time);
	}

	@Test
	void parsesMissionCrystals() {
		ParsedId id = ItemIdParser.parse(crystalLore("Summer 2026 Milk Run Mission", "18/09/2026", "4:06:31 PM"), null);
		assertTrue(id.id().startsWith("MC-"));
		assertNull(id.shortCode());
		assertEquals("Wazupbutrcup", id.owner());
		assertEquals("108a587b-8fc0-4bb2-865a-427e1ab99aad", id.ownerUuid());
		assertEquals("Summer 2026 Milk Run Mission", id.detail());
		assertEquals("18/09/2026 4:06:31 PM", id.acquired());
		// The same crystal seen again keeps its ID.
		assertEquals(id.id(), ItemIdParser.parse(crystalLore("Summer 2026 Milk Run Mission", "18/09/2026", "4:06:31 PM"), null).id());
	}

	@Test
	void eachMissionCrystalIsTrackedSeparately() {
		ItemDatabase db = ItemDatabase.load(null);
		String[][] crystals = {
				{"Summer 2026 Milk Run Mission", "18/09/2026", "4:06:31 PM"},
				{"Summer 2026 Milk Run Mission", "18/09/2026", "4:07:02 PM"},
				{"Summer 2026 Milk Run Mission", "19/09/2026", "4:06:31 PM"},
				{"Autumn 2026 Harvest Mission", "18/09/2026", "4:06:31 PM"}};
		for (String[] c : crystals) {
			List<String> lore = crystalLore(c[0], c[1], c[2]);
			db.observe(ItemIdParser.parse(lore, null), new ItemInfo("Mission Crystal", "minecraft:end_crystal", lore, List.of()),
					new Sighting("container:chest", "Container: Chest", null, null, null, null, null), "s", 1);
		}
		assertEquals(4, db.size());
		assertEquals(4, db.countByCategory().get("Mission Crystal"));
		assertEquals(3, db.search("milk run").size());
		assertEquals("Mission Crystal - Autumn 2026 Harvest Mission", db.search("harvest").getFirst().label());
	}

	@Test
	void toolSearchCommandUsesShortCode() {
		ItemRecord withCode = new ItemRecord();
		withCode.id = "#MSLAVNM6";
		withCode.shortCode = "MSLAVNM6";
		assertEquals("/toolsearch #MSLAVNM6", TrackerScreen.toolSearchCommand(withCode));
	}

	@Test
	void recognisesMissionCrystals() {
		assertEquals("Mission Crystal", ItemIdParser.category("minecraft:amethyst_shard", "Mission Crystal", List.of()));
		assertEquals("Mission Crystal", ItemIdParser.category("minecraft:prismarine_crystals", "Mining Crystal", List.of("Use to start a mission")));
		assertEquals("Mission Crystal", ItemIdParser.category("minecraft:emerald", "Daily Mission", List.of()));
		assertEquals("Item", ItemIdParser.category("minecraft:end_crystal", "End Crystal", List.of()));
		assertEquals("Tool", ItemIdParser.category("minecraft:netherite_pickaxe", "*Mythic Pick*", MYTHIC_PICK_LORE));
	}

	@Test
	void removesItems() {
		ItemDatabase db = ItemDatabase.load(null);
		List<String> bonemeal = List.of("#MD16A8IL Item Unique ID", "Wazupbutrcup");
		db.observe(ItemIdParser.parse(MYTHIC_PICK_LORE, null), new ItemInfo("*Mythic Pick*", "minecraft:netherite_pickaxe", MYTHIC_PICK_LORE, List.of()), inv("a"), "s", 1);
		db.observe(ItemIdParser.parse(bonemeal, null), new ItemInfo("Boosted Bonemeal", "minecraft:bone_meal", bonemeal, List.of()), inv("a"), "s", 2);

		assertEquals("*Mythic Pick*", db.remove("#LWZOZGBW").name);
		assertNull(db.remove("#LWZOZGBW"));
		assertEquals(1, db.size());
		assertEquals(1, db.removeAll(List.of("#MD16A8IL", "#NOPE")));
		assertEquals(0, db.size());
	}

	@Test
	void filtersByOwnerOrLastHolder() {
		ItemDatabase db = ItemDatabase.load(null);
		List<String> pick = MYTHIC_PICK_LORE;
		List<String> bonemeal = List.of("#MD16A8IL Item Unique ID", "Wazupbutrcup");
		List<String> sword = List.of("#SW0RD123 Item Unique ID", "Steve");
		db.observe(ItemIdParser.parse(pick, null), new ItemInfo("*Mythic Pick*", "minecraft:netherite_pickaxe", pick, List.of()), inv("Wazupbutrcup"), "s", 1);
		db.observe(ItemIdParser.parse(bonemeal, null), new ItemInfo("Boosted Bonemeal", "minecraft:bone_meal", bonemeal, List.of()), inv("Wazupbutrcup"), "s", 2);
		// Wazupbutrcup's pick is now seen on Steve; Steve's own sword is in a chest.
		db.observe(ItemIdParser.parse(pick, null), new ItemInfo("*Mythic Pick*", "minecraft:netherite_pickaxe", pick, List.of()),
				new Sighting("equip:Steve", "Equipped", "Steve", "minecraft:overworld", 0, 64, 0), "s", 3);
		db.observe(ItemIdParser.parse(sword, null), new ItemInfo("Sword", "minecraft:diamond_sword", sword, List.of()),
				new Sighting("container:chest", "Container: Chest", null, null, null, null, null), "s", 4);

		ItemRecord pickRecord = db.get("#LWZOZGBW");
		assertTrue(ItemDatabase.involvesPlayer(pickRecord, "wazupbutrcup"));
		assertTrue(ItemDatabase.involvesPlayer(pickRecord, "STEVE"));
		assertFalse(ItemDatabase.involvesPlayer(db.get("#MD16A8IL"), "Steve"));

		var counts = db.playerCounts();
		assertEquals("Steve", counts.get(0).getKey());
		assertEquals(2, counts.get(0).getValue());
		assertEquals("Wazupbutrcup", counts.get(1).getKey());
		assertEquals(2, counts.get(1).getValue());
		assertEquals(2, counts.size());
	}

	@Test
	void alertsWhenYourItemTurnsUpElsewhere() {
		ItemDatabase db = ItemDatabase.load(null);
		ParsedId pick = ItemIdParser.parse(MYTHIC_PICK_LORE, null);
		ItemInfo info = new ItemInfo("*Mythic Pick*", "minecraft:netherite_pickaxe", MYTHIC_PICK_LORE, List.of());
		long t = 1_000_000;
		db.observe(pick, info, inv("Wazupbutrcup"), "s", t);
		ItemRecord r = db.get(pick.id());

		Sighting onSteve = new Sighting("equip:Steve", "Equipped", "Steve", "minecraft:overworld", 10, 64, 20);
		assertEquals(ItemDatabase.Observation.NEW_PLACE, db.observeDetailed(pick, info, onSteve, "s", t + 60_000));
		assertEquals("Equipped (Steve) @ 10 64 20 overworld", StrayAlerts.check(r, onSteve, "Wazupbutrcup", t + 60_000));
		// Same place again: no new sighting, so the scanner doesn't re-check.
		assertEquals(ItemDatabase.Observation.SAME_PLACE, db.observeDetailed(pick, info,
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
	void diffsPairLevelUpgrades() {
		List<LoreDiff.Change> changes = LoreDiff.diff(
				List.of("#MD16A8IL Item Unique ID", "Wazupbutrcup", "(BOOST) II", "Common"),
				List.of("#MD16A8IL Item Unique ID", "Wazupbutrcup", "(BOOST) III", "Common", "(MAGIC) I"),
				List.of("Wazupbutrcup"));
		assertEquals(2, changes.size());
		assertEquals("(BOOST) II → (BOOST) III", changes.get(0).describe());
		assertEquals("Added (MAGIC) I", changes.get(1).describe());
		// Names ending in letters that look like Roman numerals aren't mangled.
		assertEquals("wazupbutrcup", LoreDiff.base("Wazupbutrcup"));
		assertEquals("fortune", LoreDiff.base("Fortune IV"));
	}

	@Test
	void logsUpgradesAndOwnerChanges() {
		ItemDatabase db = ItemDatabase.load(null);
		List<String> v1 = List.of("#MD16A8IL Item Unique ID", "Wazupbutrcup", "108a587b-8fc0-4bb2-865a-427e1ab99aad", "(BOOST) II");
		List<String> v2 = List.of("#MD16A8IL Item Unique ID", "Wazupbutrcup", "108a587b-8fc0-4bb2-865a-427e1ab99aad", "(BOOST) III");
		List<String> v3 = List.of("#MD16A8IL Item Unique ID", "Steve", "00000000-0000-0000-0000-000000000002", "(BOOST) III");
		db.observe(ItemIdParser.parse(v1, null), new ItemInfo("Boosted Bonemeal", "minecraft:bone_meal", v1, List.of("Fortune III")), inv("Wazupbutrcup"), "s", 1);
		db.observe(ItemIdParser.parse(v1, null), new ItemInfo("Boosted Bonemeal", "minecraft:bone_meal", v1, List.of("Fortune III")), inv("Wazupbutrcup"), "s", 2);
		db.observe(ItemIdParser.parse(v2, null), new ItemInfo("Boosted Bonemeal", "minecraft:bone_meal", v2, List.of("Fortune IV")), inv("Wazupbutrcup"), "s", 3);
		db.observe(ItemIdParser.parse(v3, null), new ItemInfo("Boosted Bonemeal", "minecraft:bone_meal", v3, List.of("Fortune IV")), inv("Wazupbutrcup"), "s", 4);

		ItemRecord r = db.get("#MD16A8IL");
		assertEquals(3, r.changes.size());
		assertEquals("Upgrade", r.changes.get(0).kind);
		assertEquals("(BOOST) II → (BOOST) III", r.changes.get(0).describe());
		assertEquals("Enchant", r.changes.get(1).kind);
		assertEquals("Fortune III → Fortune IV", r.changes.get(1).describe());
		assertEquals("Owner", r.changes.get(2).kind);
		assertEquals("Wazupbutrcup → Steve", r.changes.get(2).describe());
		assertEquals(List.of("Wazupbutrcup", "Steve"), ItemDatabase.ownerChain(r));
		assertEquals(1, db.search("boost) iii").size());
	}

	@Test
	void notesAreSearchableAndClearable() {
		ItemDatabase db = ItemDatabase.load(null);
		db.observe(ItemIdParser.parse(MYTHIC_PICK_LORE, null), new ItemInfo("*Mythic Pick*", "minecraft:netherite_pickaxe", MYTHIC_PICK_LORE, List.of()), inv("a"), "s", 1);
		db.setNote("#LWZOZGBW", "  lent to Steve  ");
		assertEquals("lent to Steve", db.get("#LWZOZGBW").note);
		assertEquals(1, db.search("lent").size());
		db.setNote("#LWZOZGBW", " ");
		assertNull(db.get("#LWZOZGBW").note);
	}

	@Test
	void shareFilesRoundTripAndMerge(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
		List<String> bonemeal = List.of("#MD16A8IL Item Unique ID", "Wazupbutrcup", "(BOOST) II");
		List<String> sword = List.of("#SW0RD123 Item Unique ID", "Steve");

		ItemDatabase friend = ItemDatabase.load(null);
		friend.observe(ItemIdParser.parse(MYTHIC_PICK_LORE, null), new ItemInfo("*Mythic Pick*", "minecraft:netherite_pickaxe", MYTHIC_PICK_LORE, List.of()),
				new Sighting("equip:Wazupbutrcup", "Equipped", "Wazupbutrcup", "minecraft:overworld", 1, 2, 3), "s", 500);
		friend.observe(ItemIdParser.parse(sword, null), new ItemInfo("Sword", "minecraft:diamond_sword", sword, List.of()), inv("Steve"), "s", 600);
		friend.setNote("#SW0RD123", "private note");
		java.nio.file.Path file = friend.exportShare(dir.resolve("share.json"), "Steve", 700);

		ItemDatabase mine = ItemDatabase.load(null);
		mine.observe(ItemIdParser.parse(MYTHIC_PICK_LORE, null), new ItemInfo("*Mythic Pick*", "minecraft:netherite_pickaxe", MYTHIC_PICK_LORE, List.of()), inv("Wazupbutrcup"), "s", 100);
		mine.observe(ItemIdParser.parse(bonemeal, null), new ItemInfo("Boosted Bonemeal", "minecraft:bone_meal", bonemeal, List.of()), inv("Wazupbutrcup"), "s", 100);
		mine.setNote("#LWZOZGBW", "my pick");

		ItemDatabase.ShareFile share = ItemDatabase.readShare(file);
		assertEquals("Steve", share.exportedBy);
		ItemDatabase.MergeResult result = mine.merge(share.items, share.exportedBy);
		assertEquals(1, result.added());
		assertEquals(1, result.updated());
		assertEquals(3, mine.size());

		ItemRecord pick = mine.get("#LWZOZGBW");
		assertEquals("my pick", pick.note);
		assertEquals(2, pick.sightings.size());
		assertEquals("Steve", pick.lastSighting().via);
		assertTrue(pick.lastSighting().describe().endsWith("[seen by Steve]"));
		assertNull(mine.get("#SW0RD123").note);

		// Importing the same file again changes nothing.
		ItemDatabase.MergeResult again = mine.merge(ItemDatabase.readShare(file).items, "Steve");
		assertEquals(0, again.added());
		assertEquals(0, again.updated());
	}

	@Test
	void rejectsFilesThatAreNotShareFiles(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
		java.nio.file.Path file = dir.resolve("random.json");
		java.nio.file.Files.writeString(file, "{\"hello\": 1}");
		org.junit.jupiter.api.Assertions.assertThrows(java.io.IOException.class, () -> ItemDatabase.readShare(file));
	}

	@Test
	void friendsSightingIsNotOverwrittenByYours() {
		ItemDatabase db = ItemDatabase.load(null);
		ItemInfo info = new ItemInfo("*Mythic Pick*", "minecraft:netherite_pickaxe", MYTHIC_PICK_LORE, List.of());
		ItemRecord theirs = new ItemRecord();
		theirs.id = "#LWZOZGBW";
		theirs.shortCode = "LWZOZGBW";
		theirs.name = "*Mythic Pick*";
		theirs.lore = MYTHIC_PICK_LORE;
		theirs.firstSeen = 10;
		theirs.lastSeen = 10;
		Sighting friendSaw = inv("Wazupbutrcup");
		friendSaw.first = 10;
		friendSaw.last = 10;
		theirs.sightings.add(friendSaw);
		db.merge(List.of(theirs), "Steve");

		db.observe(ItemIdParser.parse(MYTHIC_PICK_LORE, null), info, inv("Wazupbutrcup"), "s", 500);
		ItemRecord r = db.get("#LWZOZGBW");
		assertEquals(2, r.sightings.size());
		assertEquals("Steve", r.sightings.get(0).via);
		assertEquals(10, r.sightings.get(0).last);
		assertNull(r.lastSighting().via);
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

	@Test
	void onlyTimestampChangesAreNotUrgentToSave() {
		ItemDatabase db = ItemDatabase.load(null);
		ParsedId pick = ItemIdParser.parse(MYTHIC_PICK_LORE, null);
		ItemInfo info = new ItemInfo("*Mythic Pick*", "minecraft:netherite_pickaxe", MYTHIC_PICK_LORE, List.of());
		db.observe(pick, info, inv("a"), "s", 1);
		assertTrue(db.isDirty());
		db.save();
		assertFalse(db.hasUnsavedChanges());

		db.observe(pick, info, inv("a"), "s", 2);
		assertFalse(db.isDirty());
		assertTrue(db.hasUnsavedChanges());

		db.observe(pick, info, new Sighting("container:chest", "Container: Chest", null, null, null, null, null), "s", 3);
		assertTrue(db.isDirty());
	}

	@Test
	void nearbyTrackingIsOffByDefault() {
		assertFalse(new TrackerConfig().trackNearby);
	}

	private static Sighting inv(String name) {
		return new Sighting("inv:" + name, "Inventory", name, null, null, null, null);
	}
}
