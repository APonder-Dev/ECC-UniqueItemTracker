package dev.aponder.uniqueitemtracker.parse;

import dev.aponder.uniqueitemtracker.parse.ItemIdParser.ParsedId;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ItemIdParserTest {
	static final List<String> MYTHIC_PICK_LORE = List.of(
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
	void customDataSkipsPeoplesUuids() {
		// Every item a player owns shares their UUID; using it would merge all their items into one.
		assertNull(ItemIdParser.parseCustomData("{PublicBukkitValues:{\"ecc:owner_uuid\":\"108a587b-8fc0-4bb2-865a-427e1ab99aad\"}}"));
		assertNull(ItemIdParser.parseCustomData("{PlayerUUID:[I; 1, 2, 3, 4]}"));
		assertEquals("00000000-0000-0000-0000-000000000009", ItemIdParser.parseCustomData(
				"{PublicBukkitValues:{\"ecc:owner_uuid\":\"108a587b-8fc0-4bb2-865a-427e1ab99aad\",\"ecc:item_uuid\":\"00000000-0000-0000-0000-000000000009\"}}"));
	}

	@Test
	void uuidOnlyItemsKeepTheirIdWhenLoreNumbersChange() {
		ParsedId before = ItemIdParser.parse(List.of("Blessed", "Uses: 5", "(BOOST) II", "00000000-0000-0000-0000-000000000001"), null);
		ParsedId after = ItemIdParser.parse(List.of("Blessed", "Uses: 4", "(BOOST) III", "00000000-0000-0000-0000-000000000001"), null);
		assertEquals(before.id(), after.id());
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
	void recognisesMissionCrystals() {
		assertEquals("Mission Crystal", ItemIdParser.category("minecraft:amethyst_shard", "Mission Crystal", List.of()));
		assertEquals("Mission Crystal", ItemIdParser.category("minecraft:prismarine_crystals", "Mining Crystal", List.of("Use to start a mission")));
		assertEquals("Mission Crystal", ItemIdParser.category("minecraft:emerald", "Daily Mission", List.of()));
		assertEquals("Item", ItemIdParser.category("minecraft:end_crystal", "End Crystal", List.of()));
		assertEquals("Tool", ItemIdParser.category("minecraft:netherite_pickaxe", "*Mythic Pick*", MYTHIC_PICK_LORE));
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
}
