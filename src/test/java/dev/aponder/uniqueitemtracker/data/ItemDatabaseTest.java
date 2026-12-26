package dev.aponder.uniqueitemtracker.data;

import dev.aponder.uniqueitemtracker.data.ItemDatabase.ItemInfo;
import dev.aponder.uniqueitemtracker.data.ItemDatabase.ItemRecord;
import dev.aponder.uniqueitemtracker.data.ItemDatabase.Sighting;
import dev.aponder.uniqueitemtracker.parse.ItemIdParser;
import dev.aponder.uniqueitemtracker.parse.ItemIdParser.ParsedId;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ItemDatabaseTest {
	private static final List<String> MYTHIC_PICK_LORE = List.of(
			"#LWZOZGBW Item Unique ID",
			"Wazupbutrcup",
			"108a587b-8fc0-4bb2-865a-427e1ab99aad",
			"(MAGIC) III",
			"(MYTHIC) III",
			"**The exclusive Mythic Pick!**",
			"\"Among the rarest of tools!\"");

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
	void favoritesArePersonalAndNotShared() {
		ItemDatabase db = ItemDatabase.load(null);
		db.observe(ItemIdParser.parse(MYTHIC_PICK_LORE, null), new ItemInfo("*Mythic Pick*", "minecraft:netherite_pickaxe", MYTHIC_PICK_LORE, List.of()), inv("a"), "s", 1);
		assertFalse(db.get("#LWZOZGBW").pinned);
		db.setPinned("#LWZOZGBW", true);
		assertTrue(db.get("#LWZOZGBW").pinned);
		db.setPinned("#LWZOZGBW", false);
		assertFalse(db.get("#LWZOZGBW").pinned);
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

	@Test
	void malformedShareRecordsAreCleanedUpNotCrashing() {
		ItemDatabase db = ItemDatabase.load(null);
		ItemRecord noId = new ItemRecord();
		ItemRecord broken = new ItemRecord();
		broken.id = "#BROKEN1";
		broken.itemType = "minecraft:diamond_sword";
		broken.lore = null;
		broken.enchantments = null;
		broken.changes = null;
		broken.sightings = new java.util.ArrayList<>(java.util.Arrays.asList(
				null, new Sighting(null, "On ground", null, null, null, null, null)));

		assertEquals(1, db.merge(java.util.Arrays.asList(null, noId, broken), "Steve").added());
		ItemRecord r = db.get("#BROKEN1");
		assertTrue(r.lore.isEmpty() && r.enchantments.isEmpty() && r.changes.isEmpty() && r.sightings.isEmpty());
		assertEquals("Weapon", r.category);
		// Searching walks every list; it must not trip over what was null.
		assertEquals(1, db.search("broken").size());
		ParsedId parsed = new ParsedId("#BROKEN1", "BROKEN1", null, null, "lore");
		db.observe(parsed, new ItemInfo("Sword", "minecraft:diamond_sword", List.of(), List.of()), inv("Wazupbutrcup"), "s", 5_000);
		assertEquals(1, r.sightings.size());
	}

	@Test
	void savesInTheBackgroundAndLoadsBack(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
		java.nio.file.Path file = dir.resolve("items.json");
		ItemDatabase db = ItemDatabase.load(file);
		db.observe(ItemIdParser.parse(MYTHIC_PICK_LORE, null),
				new ItemInfo("Mythic Pick", "minecraft:netherite_pickaxe", MYTHIC_PICK_LORE, List.of()), inv("Wazupbutrcup"), "ecc", 1000);
		db.saveAsync().get();
		assertFalse(db.hasUnsavedChanges());
		// Compact, not pretty-printed: big lists stay small.
		assertFalse(java.nio.file.Files.readString(file).contains("\n"));
		ItemDatabase reloaded = ItemDatabase.load(file);
		assertEquals("Mythic Pick", reloaded.get("#LWZOZGBW").name);
		assertEquals(1, reloaded.get("#LWZOZGBW").sightings.size());
	}

	@Test
	void saveCopyKeepsEveryField() throws Exception {
		ItemRecord r = new ItemRecord();
		for (java.lang.reflect.Field f : ItemRecord.class.getFields()) {
			if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
				continue;
			}
			Class<?> t = f.getType();
			if (t == String.class) {
				f.set(r, f.getName() + "-value");
			} else if (t == long.class) {
				f.setLong(r, 42);
			} else if (t == boolean.class) {
				f.setBoolean(r, true);
			} else if (t == List.class) {
				// Filled in below with real elements.
			} else {
				throw new AssertionError("copy() test doesn't know how to fill " + f.getName() + "; add it to both");
			}
		}
		r.lore = new java.util.ArrayList<>(List.of("a"));
		r.enchantments = new java.util.ArrayList<>(List.of("Efficiency V"));
		Sighting s = inv("Steve");
		s.first = 1;
		s.last = 2;
		s.via = "Alex";
		r.sightings = new java.util.ArrayList<>(List.of(s));
		r.changes = new java.util.ArrayList<>(List.of(new ItemDatabase.ItemChange(3, ItemDatabase.ItemChange.OWNER, "A", "B")));
		com.google.gson.Gson gson = new com.google.gson.Gson();
		assertEquals(gson.toJson(r), gson.toJson(r.copy()));
	}

	@Test
	void oldLoreHashIdsAreRekeyedAndDuplicatesCombined(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
		// 1.0.0 split this item in two when "Uses" went from 5 to 4.
		String uuid = "00000000-0000-0000-0000-000000000001";
		String json = "[" + oldRecord("U-OLD0000001", "Uses: 5", uuid, 100, 200, "inv:Steve")
				+ "," + oldRecord("U-OLD0000002", "Uses: 4", uuid, 300, 400, "container:Chest") + "]";
		java.nio.file.Path file = dir.resolve("items.json");
		java.nio.file.Files.writeString(file, json);

		ItemDatabase db = ItemDatabase.load(file);
		assertEquals(1, db.size());
		ItemRecord r = db.all().getFirst();
		assertEquals(ItemIdParser.parse(List.of("Blessed", "Uses: 3", uuid), null).id(), r.id);
		assertEquals(List.of("Blessed", "Uses: 4", uuid), r.lore); // the newer one's details
		assertEquals(100, r.firstSeen);
		assertEquals(2, r.sightings.size());
		assertTrue(db.isDirty());
	}

	private static String oldRecord(String id, String uses, String uuid, long first, long last, String key) {
		return "{\"id\":\"" + id + "\",\"name\":\"Charm\",\"itemType\":\"minecraft:paper\",\"lore\":[\"Blessed\",\"" + uses
				+ "\",\"" + uuid + "\"],\"firstSeen\":" + first + ",\"lastSeen\":" + last
				+ ",\"sightings\":[{\"key\":\"" + key + "\",\"where\":\"x\",\"first\":" + first + ",\"last\":" + last + "}]}";
	}

	private static List<String> crystalLore(String mission, String date, String time) {
		return List.of(
				"Official Mission Completion Certificate!",
				"Mission: " + mission,
				"Acquired by: Wazupbutrcup",
				"108a587b-8fc0-4bb2-865a-427e1ab99aad",
				"Date: " + date + " Time: " + time);
	}

	private static Sighting inv(String name) {
		return new Sighting("inv:" + name, "Inventory", name, null, null, null, null);
	}
}
