package dev.aponder.uniqueitemtracker.parse;

import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pulls a server-assigned unique ID out of an item's lore (and, as a fallback, its custom data).
 *
 * <p>Known lore format:
 * <pre>
 * #LWZOZGBW Item Unique ID
 * Wazupbutrcup
 * 108a587b-8fc0-4bb2-865a-427e1ab99aad
 * </pre>
 * The short code ("#LWZOZGBW") is the item's own ID and the primary key. The UUID line is the
 * owner's player UUID (every item they own shows the same one), so it is only used as a key
 * when no short code is present.
 */
public final class ItemIdParser {
	private static final Pattern FORMATTING_CODE = Pattern.compile("§[0-9a-fk-orx]", Pattern.CASE_INSENSITIVE);
	private static final Pattern UUID_PATTERN = Pattern.compile(
			"\\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\b", Pattern.CASE_INSENSITIVE);
	private static final Pattern MARKER = Pattern.compile("unique\\s*id", Pattern.CASE_INSENSITIVE);
	/** "#LWZOZGBW Item Unique ID" */
	private static final Pattern CODE_BEFORE_MARKER = Pattern.compile("^[^A-Za-z0-9#]*#?(?!item\\b)([A-Za-z0-9]{4,})\\s+(?:item\\s+)?unique\\s*id", Pattern.CASE_INSENSITIVE);
	/** "Item Unique ID: LWZOZGBW" */
	private static final Pattern CODE_AFTER_MARKER = Pattern.compile("unique\\s*id\\s*[:#-]?\\s*#?([A-Za-z0-9]{4,})", Pattern.CASE_INSENSITIVE);
	/*
	 * Mission Crystal lore (no #code; the UUID is the owner's):
	 *   Official Mission Completion Certificate!
	 *   Mission: Summer 2026 Milk Run Mission
	 *   Acquired by: Wazupbutrcup
	 *   108a587b-8fc0-4bb2-865a-427e1ab99aad
	 *   Date: 18/09/2026 Time: 4:06:31 PM
	 */
	private static final Pattern MISSION_LINE = Pattern.compile("^Mission:\\s*(.+)$", Pattern.CASE_INSENSITIVE);
	private static final Pattern ACQUIRED_BY = Pattern.compile("^Acquired by:\\s*([A-Za-z0-9_]{1,16})", Pattern.CASE_INSENSITIVE);
	private static final Pattern DATE_LINE = Pattern.compile("^Date:\\s*(.+?)(?:\\s+Time:\\s*(.+))?$", Pattern.CASE_INSENSITIVE);
	private static final Pattern PLAYER_NAME = Pattern.compile("^[A-Za-z0-9_]{3,16}$");

	/** {@code "plugin:unique_id": "uuid"} in custom data; only keys that look like an ID are trusted. */
	private static final Pattern CUSTOM_STRING_ID = Pattern.compile(
			"\"?([\\w:.\\-]*(?:uuid|unique)[\\w:.\\-]*)\"?\\s*:\\s*\"?([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})",
			Pattern.CASE_INSENSITIVE);
	/**
	 * Keys like "owner_uuid" or "player_uuid" hold a person's UUID, which every item they own shares;
	 * using one as the item's ID would merge all of that person's items into one.
	 */
	private static final Pattern PERSON_KEY = Pattern.compile("owner|player|creator|crafter|maker|profile|(?:made|acquired|signed)_?by", Pattern.CASE_INSENSITIVE);
	/** {@code uuid: [I; 1, 2, 3, 4]} in custom data. */
	private static final Pattern CUSTOM_INT_ARRAY_ID = Pattern.compile(
			"\"?([\\w:.\\-]*(?:uuid|unique)[\\w:.\\-]*)\"?\\s*:\\s*\\[I;\\s*(-?\\d+),\\s*(-?\\d+),\\s*(-?\\d+),\\s*(-?\\d+)\\s*]",
			Pattern.CASE_INSENSITIVE);

	/**
	 * @param detail   extra label that tells otherwise identical-looking items apart (a crystal's mission)
	 * @param acquired when the server says the item was obtained, as printed in the lore
	 */
	public record ParsedId(String id, String shortCode, String owner, String ownerUuid, String source, String detail, String acquired) {
		public ParsedId(String id, String shortCode, String owner, String ownerUuid, String source) {
			this(id, shortCode, owner, ownerUuid, source, null, null);
		}
	}

	private ItemIdParser() {}

	/** Returns the item's unique ID, or null if it doesn't carry one. */
	public static ParsedId parse(List<String> loreLines, String customData) {
		ParsedId fromLore = parseLore(loreLines);
		if (fromLore != null) {
			return fromLore;
		}
		String fromCustom = parseCustomData(customData);
		return fromCustom == null ? null : new ParsedId(fromCustom, null, null, null, "custom_data");
	}

	public static ParsedId parseLore(List<String> rawLines) {
		if (rawLines == null || rawLines.isEmpty()) {
			return null;
		}
		List<String> lines = rawLines.stream().map(ItemIdParser::clean).toList();

		int marker = -1;
		for (int i = 0; i < lines.size(); i++) {
			if (MARKER.matcher(lines.get(i)).find()) {
				marker = i;
				break;
			}
		}

		// Prefer a UUID after the marker; otherwise any UUID in the lore.
		int uuidLine = -1;
		String uuid = null;
		for (int i = Math.max(marker, 0); i < lines.size() && uuid == null; i++) {
			Matcher m = UUID_PATTERN.matcher(lines.get(i));
			if (m.find()) {
				uuid = m.group().toLowerCase(Locale.ROOT);
				uuidLine = i;
			}
		}
		if (uuid == null && marker > 0) {
			for (int i = 0; i < marker && uuid == null; i++) {
				Matcher m = UUID_PATTERN.matcher(lines.get(i));
				if (m.find()) {
					uuid = m.group().toLowerCase(Locale.ROOT);
				}
			}
		}

		String shortCode = null;
		String owner = null;
		if (marker >= 0) {
			String markerLine = lines.get(marker);
			Matcher before = CODE_BEFORE_MARKER.matcher(markerLine);
			Matcher after = CODE_AFTER_MARKER.matcher(markerLine);
			if (before.find()) {
				shortCode = before.group(1).toUpperCase(Locale.ROOT);
			} else if (after.find() && !UUID_PATTERN.matcher(markerLine).find()) {
				shortCode = after.group(1).toUpperCase(Locale.ROOT);
			}
			int end = uuidLine > marker ? uuidLine : Math.min(lines.size(), marker + 3);
			for (int i = marker + 1; i < end; i++) {
				if (PLAYER_NAME.matcher(lines.get(i)).matches()) {
					owner = lines.get(i);
					break;
				}
			}
		}

		if (shortCode != null) {
			return new ParsedId("#" + shortCode, shortCode, owner, uuid, "lore");
		}
		ParsedId mission = parseMissionCrystal(lines, uuid);
		if (mission != null) {
			return mission;
		}
		if (uuid != null) {
			// Only the owner's UUID: every item they own shares it, so key on the lore instead.
			return new ParsedId("U-" + hash(stableLore(lines)), null, owner, uuid, "lore");
		}
		return null;
	}

	/** Each crystal is unique by mission, owner and the exact time it was acquired. */
	static ParsedId parseMissionCrystal(List<String> lines, String uuid) {
		String mission = null;
		String owner = null;
		String acquired = null;
		for (String line : lines) {
			Matcher m;
			if (mission == null && (m = MISSION_LINE.matcher(line)).find()) {
				mission = m.group(1).strip();
			} else if (owner == null && (m = ACQUIRED_BY.matcher(line)).find()) {
				owner = m.group(1);
			} else if (acquired == null && (m = DATE_LINE.matcher(line)).find()) {
				acquired = m.group(2) == null ? m.group(1).strip() : m.group(1).strip() + " " + m.group(2).strip();
			}
		}
		if (mission == null || (owner == null && acquired == null)) {
			return null;
		}
		String id = "MC-" + hash(mission + "|" + owner + "|" + uuid + "|" + acquired);
		return new ParsedId(id, null, owner, uuid, "lore", mission, acquired);
	}

	/**
	 * The lore with levels and numbers taken out, so an item whose lore counts something ("Uses: 5",
	 * "(BOOST) II") keeps the same ID as those go up or down.
	 */
	static String stableLore(List<String> lines) {
		StringBuilder sb = new StringBuilder();
		for (String line : lines) {
			sb.append(LoreDiff.base(line).replaceAll("\\d[\\d,.]*", "#")).append('\n');
		}
		return sb.toString();
	}

	/** Stable 10-character code for a piece of text. */
	static String hash(String text) {
		return UUID.nameUUIDFromBytes(text.getBytes(java.nio.charset.StandardCharsets.UTF_8))
				.toString().replace("-", "").substring(0, 10).toUpperCase(Locale.ROOT);
	}

	public static String parseCustomData(String snbt) {
		if (snbt == null || snbt.isEmpty()) {
			return null;
		}
		Matcher m = CUSTOM_STRING_ID.matcher(snbt);
		while (m.find()) {
			if (!PERSON_KEY.matcher(m.group(1)).find()) {
				return m.group(2).toLowerCase(Locale.ROOT);
			}
		}
		m = CUSTOM_INT_ARRAY_ID.matcher(snbt);
		while (m.find()) {
			if (PERSON_KEY.matcher(m.group(1)).find()) {
				continue;
			}
			long most = ((long) Integer.parseInt(m.group(2)) << 32) | (Integer.parseInt(m.group(3)) & 0xFFFFFFFFL);
			long least = ((long) Integer.parseInt(m.group(4)) << 32) | (Integer.parseInt(m.group(5)) & 0xFFFFFFFFL);
			return new UUID(most, least).toString();
		}
		return null;
	}

	public static final String MISSION_CRYSTAL = "Mission Crystal";

	/** Mission Crystal (recognised by name/lore), otherwise Tool, Weapon, Armour or Item from the item type. */
	public static String category(String itemPath, String name, List<String> lore) {
		String text = ((name == null ? "" : name) + "\n" + String.join("\n", lore == null ? List.of() : lore)).toLowerCase(Locale.ROOT);
		String lowerName = name == null ? "" : name.toLowerCase(Locale.ROOT);
		if (lowerName.contains("mission") || (text.contains("mission") && text.contains("crystal"))) {
			return MISSION_CRYSTAL;
		}
		return category(itemPath);
	}

	/** Tool, Weapon, Armour or Item, from the item's registry path. */
	public static String category(String itemPath) {
		String p = itemPath.contains(":") ? itemPath.substring(itemPath.indexOf(':') + 1) : itemPath;
		if (p.endsWith("_pickaxe") || p.endsWith("_axe") || p.endsWith("_shovel") || p.endsWith("_hoe")
				|| p.equals("shears") || p.equals("fishing_rod") || p.equals("flint_and_steel") || p.equals("brush")
				|| p.endsWith("_on_a_stick")) {
			return "Tool";
		}
		if (p.endsWith("_sword") || p.endsWith("_spear") || p.equals("bow") || p.equals("crossbow")
				|| p.equals("trident") || p.equals("mace")) {
			return "Weapon";
		}
		if (p.endsWith("_helmet") || p.endsWith("_chestplate") || p.endsWith("_leggings") || p.endsWith("_boots")
				|| p.equals("elytra") || p.equals("shield") || p.equals("turtle_helmet") || p.endsWith("_horse_armor")
				|| p.endsWith("_nautilus_armor") || p.equals("wolf_armor")) {
			return "Armour";
		}
		return "Item";
	}

	public static String clean(String line) {
		return FORMATTING_CODE.matcher(line).replaceAll("").strip();
	}
}
