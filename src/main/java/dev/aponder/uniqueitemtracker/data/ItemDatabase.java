package dev.aponder.uniqueitemtracker.data;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import dev.aponder.uniqueitemtracker.UniqueItemTrackerClient;
import dev.aponder.uniqueitemtracker.parse.ItemIdParser;
import dev.aponder.uniqueitemtracker.parse.LoreDiff;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Every unique ID seen so far, stored in config/uniqueitemtracker/items.json. */
public class ItemDatabase {
	/** Share files are pretty-printed for people to read; items.json is compact, since it can get big. */
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Gson DATA_GSON = new Gson();
	private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(r -> {
		Thread thread = new Thread(r, "UniqueItemTracker-save");
		thread.setDaemon(true);
		return thread;
	});
	/** Oldest sightings are dropped past this, except the very first one. */
	static final int MAX_SIGHTINGS = 100;
	/** Oldest changes are dropped past this. */
	static final int MAX_CHANGES = 100;
	static final String SHARE_FORMAT = "uniqueitemtracker-share";

	public static class ItemRecord {
		public String id;
		public String shortCode;
		/** Name shown in the lore under the ID line (usually who the item was made for). */
		public String owner;
		/** The owner's player UUID, shown under their name in the lore. */
		public String ownerUuid;
		/** Extra label, e.g. a Mission Crystal's mission. */
		public String detail;
		/** When the lore says it was obtained, e.g. "18/09/2026 4:06:31 PM". */
		public String acquired;
		public String name;
		public String itemType;
		public String category;
		public List<String> lore = new ArrayList<>();
		public List<String> enchantments = new ArrayList<>();
		public String server;
		public long firstSeen;
		public long lastSeen;
		public List<Sighting> sightings = new ArrayList<>();
		/** Upgrades, enchant changes and owner changes, oldest first. */
		public List<ItemChange> changes = new ArrayList<>();
		/** Your own note or tags; never included in share files. */
		public String note;
		/** Your own favorite flag; never included in share files. */
		public boolean pinned;

		public Sighting lastSighting() {
			return sightings.isEmpty() ? null : sightings.getLast();
		}

		public String label() {
			return (shortCode != null ? "#" + shortCode + " " : "") + name + (detail != null ? " - " + detail : "");
		}

		/**
		 * A copy that's safe to save from another thread while this one keeps changing: the lists and
		 * sightings that get changed in place are copied, everything else is replaced rather than edited.
		 */
		ItemRecord copy() {
			ItemRecord c = new ItemRecord();
			c.id = id;
			c.shortCode = shortCode;
			c.owner = owner;
			c.ownerUuid = ownerUuid;
			c.detail = detail;
			c.acquired = acquired;
			c.name = name;
			c.itemType = itemType;
			c.category = category;
			c.lore = lore;
			c.enchantments = enchantments;
			c.server = server;
			c.firstSeen = firstSeen;
			c.lastSeen = lastSeen;
			c.sightings = new ArrayList<>(sightings.size());
			for (Sighting s : sightings) {
				c.sightings.add(s.copy());
			}
			c.changes = changes == null ? null : new ArrayList<>(changes);
			c.note = note;
			c.pinned = pinned;
			return c;
		}
	}

	public static class ItemChange {
		public static final String OWNER = "Owner";
		public static final String UPGRADE = "Upgrade";
		public static final String ENCHANT = "Enchant";

		public long at;
		/** OWNER, UPGRADE or ENCHANT. */
		public String kind;
		/** Null when something was added. */
		public String from;
		/** Null when something was removed. */
		public String to;

		public ItemChange() {}

		public ItemChange(long at, String kind, String from, String to) {
			this.at = at;
			this.kind = kind;
			this.from = from;
			this.to = to;
		}

		public String describe() {
			return new LoreDiff.Change(from, to).describe();
		}

		String dedupeKey() {
			return at + "|" + kind + "|" + from + "|" + to;
		}
	}

	public static class Sighting {
		/** Identifies "the same place"; consecutive sightings with the same key are merged. */
		public String key;
		/** Human readable: "Inventory", "Equipped", "Container: Chest", "On ground", "Item frame". */
		public String where;
		/** Player or entity holding it, if any. */
		public String holder;
		public String dimension;
		public Integer x;
		public Integer y;
		public Integer z;
		public long first;
		public long last;
		/** Set on sightings merged in from someone else's share file: who saw it. */
		public String via;

		public Sighting() {}

		public Sighting(String key, String where, String holder, String dimension, Integer x, Integer y, Integer z) {
			this.key = key;
			this.where = where;
			this.holder = holder;
			this.dimension = dimension;
			this.x = x;
			this.y = y;
			this.z = z;
		}

		Sighting copy() {
			Sighting c = new Sighting(key, where, holder, dimension, x, y, z);
			c.first = first;
			c.last = last;
			c.via = via;
			return c;
		}

		public String describe() {
			StringBuilder sb = new StringBuilder(where);
			if (holder != null) {
				sb.append(" (").append(holder).append(')');
			}
			if (x != null) {
				sb.append(" @ ").append(x).append(' ').append(y).append(' ').append(z);
				if (dimension != null) {
					sb.append(' ').append(dimension.replace("minecraft:", ""));
				}
			}
			if (via != null) {
				sb.append(" [seen by ").append(via).append(']');
			}
			return sb.toString();
		}
	}

	/** Snapshot of an item's current details, independent of Minecraft classes. */
	public record ItemInfo(String name, String itemType, List<String> lore, List<String> enchantments) {}

	private transient Path path;
	private final Map<String, ItemRecord> items = new LinkedHashMap<>();
	private boolean dirty;
	/** Only last-seen times changed since the last save. */
	private boolean timestampsDirty;
	/** The last background write failed; try again at the next save. */
	private volatile boolean writeFailed;

	public static ItemDatabase load(Path path) {
		ItemDatabase db = new ItemDatabase();
		db.path = path;
		if (path != null && Files.exists(path)) {
			try (Reader reader = Files.newBufferedReader(path)) {
				List<ItemRecord> list = GSON.fromJson(reader, new TypeToken<List<ItemRecord>>() {}.getType());
				if (list != null) {
					int dropped = 0;
					int rekeyed = 0;
					for (ItemRecord record : list) {
						if (!normalize(record)) {
							continue;
						}
						// Before 1.0.0 was fixed, items were keyed by the owner's UUID, so every item one
						// player owned was merged into a single record. Those can't be untangled; they get
						// re-logged under their #code the next time they're seen.
						if ((record.shortCode != null && !record.id.startsWith("#")) || isKeyedByOwnerUuid(record)) {
							dropped++;
							continue;
						}
						if (record.itemType != null) {
							// Categories can gain new rules between versions; re-sort what's already logged.
							record.category = ItemIdParser.category(record.itemType, record.name, record.lore);
						}
						String stableId = stableLoreId(record);
						if (stableId != null && !stableId.equals(record.id)) {
							record.id = stableId;
							rekeyed++;
						}
						ItemRecord existing = db.items.get(record.id);
						db.items.put(record.id, existing == null ? record : combine(existing, record));
					}
					if (dropped > 0) {
						UniqueItemTrackerClient.LOGGER.info("Dropped {} records keyed by owner UUID; they will be re-logged by #code", dropped);
						db.dirty = true;
					}
					if (rekeyed > 0) {
						UniqueItemTrackerClient.LOGGER.info("Re-keyed {} code-less items so changing numbers in their lore no longer split them", rekeyed);
						db.dirty = true;
					}
				}
			} catch (Exception e) {
				UniqueItemTrackerClient.LOGGER.warn("Failed to read {}; backing it up and starting fresh", path, e);
				try {
					Files.copy(path, path.resolveSibling(path.getFileName() + ".broken-" + System.currentTimeMillis()));
				} catch (IOException ignored) {
				}
			}
		}
		return db;
	}

	/**
	 * Fills in null lists and drops unusable sightings/changes from a record read off disk or out of
	 * someone's share file. Returns false if the record has no ID and should be skipped.
	 */
	static boolean normalize(ItemRecord r) {
		if (r == null || r.id == null || r.id.isBlank()) {
			return false;
		}
		r.lore = cleaned(r.lore, java.util.Objects::nonNull);
		r.enchantments = cleaned(r.enchantments, java.util.Objects::nonNull);
		r.sightings = cleaned(r.sightings, s -> s != null && s.key != null && s.where != null);
		r.changes = cleaned(r.changes, java.util.Objects::nonNull);
		return true;
	}

	/** A fresh mutable copy (the input may be null or immutable) keeping only what passes {@code keep}. */
	private static <T> List<T> cleaned(List<T> list, java.util.function.Predicate<T> keep) {
		List<T> out = new ArrayList<>();
		if (list != null) {
			for (T t : list) {
				if (keep.test(t)) {
					out.add(t);
				}
			}
		}
		return out;
	}

	/**
	 * 1.0.0 keyed items with no #code by a hash of their exact lore, so a lore line that counts
	 * something ("Uses: 5") split one item into several records. Returns the ID such an item gets
	 * now, or null if it isn't one.
	 */
	private static String stableLoreId(ItemRecord record) {
		if (!record.id.startsWith("U-")) {
			return null;
		}
		ItemIdParser.ParsedId parsed = ItemIdParser.parseLore(record.lore);
		return parsed != null && parsed.id().startsWith("U-") ? parsed.id() : null;
	}

	/** Two records that turned out to be the same item: the more recently seen one's details, both histories. */
	private static ItemRecord combine(ItemRecord a, ItemRecord b) {
		ItemRecord keep = b.lastSeen > a.lastSeen ? b : a;
		ItemRecord other = keep == a ? b : a;
		keep.firstSeen = Math.min(keep.firstSeen, other.firstSeen);
		keep.sightings.addAll(other.sightings);
		keep.sightings.sort(Comparator.comparingLong(s -> s.first));
		while (keep.sightings.size() > MAX_SIGHTINGS) {
			keep.sightings.remove(1);
		}
		keep.changes.addAll(other.changes);
		keep.changes.sort(Comparator.comparingLong(c -> c.at));
		while (keep.changes.size() > MAX_CHANGES) {
			keep.changes.removeFirst();
		}
		if (keep.note == null) {
			keep.note = other.note;
		}
		keep.pinned |= other.pinned;
		return keep;
	}

	/** Older versions keyed code-less items (e.g. Mission Crystals) by the owner UUID in their lore. */
	private static boolean isKeyedByOwnerUuid(ItemRecord record) {
		return record.id.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
				&& record.lore.stream().anyMatch(line -> line.toLowerCase(Locale.ROOT).contains(record.id));
	}

	/** Records that the item was seen at {@code sighting}. Returns true if this ID was never seen before. */
	public enum Observation {
		/** Never seen this ID before. */
		NEW_ITEM,
		/** Known item, seen somewhere new (a sighting was added). */
		NEW_PLACE,
		/** Known item, still in the same place. */
		SAME_PLACE
	}

	public boolean observe(ItemIdParser.ParsedId parsed, ItemInfo info, Sighting sighting, String server, long now) {
		return observeDetailed(parsed, info, sighting, server, now) == Observation.NEW_ITEM;
	}

	public Observation observeDetailed(ItemIdParser.ParsedId parsed, ItemInfo info, Sighting sighting, String server, long now) {
		ItemRecord record = items.get(parsed.id());
		boolean isNew = record == null;
		if (isNew) {
			record = new ItemRecord();
			record.id = parsed.id();
			record.firstSeen = now;
			items.put(record.id, record);
		}
		int changesBefore = record.changes == null ? 0 : record.changes.size();
		if (!isNew) {
			recordChanges(record, parsed, info, now);
		}
		if (parsed.shortCode() != null) {
			record.shortCode = parsed.shortCode();
		}
		if (parsed.owner() != null) {
			record.owner = parsed.owner();
		}
		if (parsed.ownerUuid() != null) {
			record.ownerUuid = parsed.ownerUuid();
		}
		if (parsed.detail() != null) {
			record.detail = parsed.detail();
		}
		if (parsed.acquired() != null) {
			record.acquired = parsed.acquired();
		}
		record.name = info.name();
		record.itemType = info.itemType();
		record.category = ItemIdParser.category(info.itemType(), info.name(), info.lore());
		record.lore = info.lore();
		record.enchantments = info.enchantments();
		record.server = server;
		record.lastSeen = now;

		Sighting last = record.lastSighting();
		// A friend's sighting ("seen by") stays theirs; your own sighting starts a new entry.
		boolean samePlace = last != null && last.key.equals(sighting.key) && last.via == null;
		if (samePlace) {
			// Same place: just refresh it (moving holders update their position).
			last.last = now;
			last.x = sighting.x;
			last.y = sighting.y;
			last.z = sighting.z;
			last.dimension = sighting.dimension;
		} else {
			sighting.first = now;
			sighting.last = now;
			record.sightings.add(sighting);
			if (record.sightings.size() > MAX_SIGHTINGS) {
				record.sightings.remove(1);
			}
		}
		if (samePlace && !changedNow(record, changesBefore)) {
			// Only timestamps moved; saved periodically and on disconnect rather than every few seconds.
			timestampsDirty = true;
		} else {
			dirty = true;
		}
		return isNew ? Observation.NEW_ITEM : samePlace ? Observation.SAME_PLACE : Observation.NEW_PLACE;
	}

	/** Removes one item; returns it, or null if it wasn't tracked. */
	public ItemRecord remove(String id) {
		ItemRecord removed = items.remove(id);
		if (removed != null) {
			dirty = true;
		}
		return removed;
	}

	/** Removes every listed item; returns how many were tracked. */
	public int removeAll(java.util.Collection<String> ids) {
		int count = 0;
		for (String id : ids) {
			if (remove(id) != null) {
				count++;
			}
		}
		return count;
	}

	private static boolean changedNow(ItemRecord record, int changesBefore) {
		return record.changes != null && record.changes.size() != changesBefore;
	}

	/** Logs owner changes and lore / enchantment upgrades since the item was last seen. */
	private static void recordChanges(ItemRecord record, ItemIdParser.ParsedId parsed, ItemInfo info, long now) {
		if (record.owner != null && parsed.owner() != null && !record.owner.equalsIgnoreCase(parsed.owner())) {
			addChange(record, new ItemChange(now, ItemChange.OWNER, record.owner, parsed.owner()));
		}
		List<String> ignore = java.util.Arrays.asList(record.owner, parsed.owner());
		for (LoreDiff.Change c : LoreDiff.diff(record.lore, info.lore(), ignore)) {
			addChange(record, new ItemChange(now, ItemChange.UPGRADE, c.from(), c.to()));
		}
		for (LoreDiff.Change c : LoreDiff.diff(record.enchantments, info.enchantments(), List.of())) {
			addChange(record, new ItemChange(now, ItemChange.ENCHANT, c.from(), c.to()));
		}
	}

	private static void addChange(ItemRecord record, ItemChange change) {
		if (record.changes == null) {
			record.changes = new ArrayList<>();
		}
		record.changes.add(change);
		if (record.changes.size() > MAX_CHANGES) {
			record.changes.removeFirst();
		}
	}

	/** Every owner the item has had, in order: the first known owner, then each new one. */
	public static List<String> ownerChain(ItemRecord r) {
		List<String> chain = new ArrayList<>();
		if (r.changes != null) {
			for (ItemChange c : r.changes) {
				if (ItemChange.OWNER.equals(c.kind)) {
					if (chain.isEmpty() && c.from != null) {
						chain.add(c.from);
					}
					chain.add(c.to);
				}
			}
		}
		if (chain.isEmpty() && r.owner != null) {
			chain.add(r.owner);
		}
		return chain;
	}

	/** Sets or (with a blank note) clears your note on an item. */
	public void setNote(String id, String note) {
		ItemRecord r = items.get(id);
		if (r == null) {
			return;
		}
		String clean = note == null || note.isBlank() ? null : note.strip();
		if (!java.util.Objects.equals(r.note, clean)) {
			r.note = clean;
			dirty = true;
		}
	}

	/** Sets or clears your favorite flag on an item. */
	public void setPinned(String id, boolean pinned) {
		ItemRecord r = items.get(id);
		if (r != null && r.pinned != pinned) {
			r.pinned = pinned;
			dirty = true;
		}
	}

	public ItemRecord get(String id) {
		return items.get(id);
	}

	public int size() {
		return items.size();
	}

	/** Most recently seen first. */
	public List<ItemRecord> all() {
		List<ItemRecord> list = new ArrayList<>(items.values());
		list.sort(Comparator.comparingLong((ItemRecord r) -> r.lastSeen).reversed());
		return list;
	}

	/** Case-insensitive match on ID, short code, owner, name, type, lore, enchantments and holders. */
	public List<ItemRecord> search(String query) {
		String q = query.toLowerCase(Locale.ROOT).replaceFirst("^#", "");
		List<ItemRecord> result = new ArrayList<>();
		for (ItemRecord r : all()) {
			if (matches(r, q)) {
				result.add(r);
			}
		}
		return result;
	}

	/** An exact ID / short code match if there is one, otherwise every search hit. */
	public List<ItemRecord> find(String query) {
		String q = query.strip().replaceFirst("^#", "");
		for (ItemRecord r : items.values()) {
			if (r.id.equalsIgnoreCase(q) || (r.shortCode != null && r.shortCode.equalsIgnoreCase(q))) {
				return List.of(r);
			}
		}
		return search(q);
	}

	private static boolean matches(ItemRecord r, String q) {
		if (contains(r.id, q) || contains(r.shortCode, q) || contains(r.owner, q) || contains(r.ownerUuid, q) || contains(r.detail, q) || contains(r.note, q) || contains(r.name, q)
				|| contains(r.itemType, q) || contains(r.category, q)) {
			return true;
		}
		for (String line : r.lore) {
			if (contains(line, q)) {
				return true;
			}
		}
		for (String line : r.enchantments) {
			if (contains(line, q)) {
				return true;
			}
		}
		for (Sighting s : r.sightings) {
			if (contains(s.holder, q) || contains(s.where, q)) {
				return true;
			}
		}
		if (r.changes != null) {
			for (ItemChange c : r.changes) {
				if (contains(c.from, q) || contains(c.to, q)) {
					return true;
				}
			}
		}
		return false;
	}

	private static boolean contains(String text, String lowerQuery) {
		return text != null && text.toLowerCase(Locale.ROOT).contains(lowerQuery);
	}

	/** True if the item is owned by {@code player} or was last seen with them (case-insensitive). */
	public static boolean involvesPlayer(ItemRecord r, String player) {
		if (r.owner != null && r.owner.equalsIgnoreCase(player)) {
			return true;
		}
		Sighting last = r.lastSighting();
		return last != null && last.holder != null && last.holder.equalsIgnoreCase(player);
	}

	/** Every owner or last holder, with how many items involve them; most items first, then by name. */
	public List<Map.Entry<String, Integer>> playerCounts() {
		Map<String, String> displayNames = new LinkedHashMap<>();
		Map<String, Integer> counts = new LinkedHashMap<>();
		for (ItemRecord r : items.values()) {
			Sighting last = r.lastSighting();
			java.util.Set<String> counted = new java.util.HashSet<>();
			for (String p : java.util.Arrays.asList(r.owner, last == null ? null : last.holder)) {
				if (p == null) {
					continue;
				}
				String key = p.toLowerCase(Locale.ROOT);
				if (counted.add(key)) {
					displayNames.putIfAbsent(key, p);
					counts.merge(key, 1, Integer::sum);
				}
			}
		}
		List<Map.Entry<String, Integer>> result = new ArrayList<>();
		for (Map.Entry<String, Integer> e : counts.entrySet()) {
			result.add(Map.entry(displayNames.get(e.getKey()), e.getValue()));
		}
		result.sort(Map.Entry.<String, Integer>comparingByValue().reversed()
				.thenComparing(e -> e.getKey().toLowerCase(Locale.ROOT)));
		return result;
	}

	public Map<String, Integer> countByCategory() {
		Map<String, Integer> counts = new LinkedHashMap<>();
		for (String c : List.of("Tool", "Weapon", "Armour", ItemIdParser.MISSION_CRYSTAL, "Item")) {
			counts.put(c, 0);
		}
		for (ItemRecord r : items.values()) {
			counts.merge(r.category == null ? "Item" : r.category, 1, Integer::sum);
		}
		return counts;
	}

	/** Something worth saving soon changed: a new item, a new place, a change, a note, a delete. */
	public boolean isDirty() {
		return dirty || writeFailed;
	}

	/** Anything unsaved at all, including last-seen times. */
	public boolean hasUnsavedChanges() {
		return dirty || timestampsDirty || writeFailed;
	}

	/** Saves now and waits for the write to finish (on quit, and before anything reads items.json). */
	public void save() {
		Future<?> write = saveAsync();
		if (write == null) {
			return;
		}
		try {
			write.get();
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		} catch (ExecutionException e) {
			UniqueItemTrackerClient.LOGGER.warn("Failed to save {}", path, e.getCause());
		}
	}

	/**
	 * Takes a cheap copy of the list and writes it on a background thread, so a big list doesn't
	 * freeze the game while it's serialized. Writes run one at a time, in order. Returns the pending
	 * write, or null if there's no file to write.
	 */
	public Future<?> saveAsync() {
		dirty = false;
		timestampsDirty = false;
		writeFailed = false;
		if (path == null) {
			return null;
		}
		List<ItemRecord> snapshot = new ArrayList<>(items.size());
		for (ItemRecord r : items.values()) {
			snapshot.add(r.copy());
		}
		Path target = path;
		return WRITER.submit(() -> {
			try {
				write(target, snapshot);
			} catch (IOException e) {
				writeFailed = true;
				UniqueItemTrackerClient.LOGGER.warn("Failed to save {}", target, e);
			}
		});
	}

	private static void write(Path path, List<ItemRecord> records) throws IOException {
		Files.createDirectories(path.getParent());
		Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
		try (Writer writer = Files.newBufferedWriter(tmp)) {
			DATA_GSON.toJson(records, writer);
		}
		Files.move(tmp, path, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
	}

	// ---- sharing ----

	public static class ShareFile {
		/** Must be SHARE_FORMAT; set on export, so random JSON files are rejected. */
		public String format;
		public int version = 1;
		public String exportedBy;
		public long exportedAt;
		public List<ItemRecord> items = new ArrayList<>();
	}

	public record MergeResult(int added, int updated) {}

	/** Writes every item (without your notes) to a file a friend can import. */
	public Path exportShare(Path file, String exportedBy, long now) throws IOException {
		ShareFile share = new ShareFile();
		share.format = SHARE_FORMAT;
		share.exportedBy = exportedBy;
		share.exportedAt = now;
		for (ItemRecord r : items.values()) {
			ItemRecord copy = GSON.fromJson(GSON.toJsonTree(r), ItemRecord.class);
			copy.note = null;
			copy.pinned = false;
			share.items.add(copy);
		}
		Files.createDirectories(file.getParent());
		try (Writer w = Files.newBufferedWriter(file)) {
			GSON.toJson(share, w);
		}
		return file;
	}

	/** Reads a share file; throws if it isn't one. */
	public static ShareFile readShare(Path file) throws IOException {
		try (Reader reader = Files.newBufferedReader(file)) {
			ShareFile share = GSON.fromJson(reader, ShareFile.class);
			if (share == null || !SHARE_FORMAT.equals(share.format) || share.items == null) {
				throw new IOException(file.getFileName() + " is not a Unique Item Tracker share file");
			}
			return share;
		} catch (com.google.gson.JsonParseException e) {
			throw new IOException(file.getFileName() + " could not be read: " + e.getMessage(), e);
		}
	}

	/**
	 * Merges someone else's items into this list. New items are added; known ones gain the other
	 * person's sightings and changes, and take their details if they saw the item more recently.
	 * Your notes are kept.
	 */
	public MergeResult merge(List<ItemRecord> incoming, String via) {
		int added = 0;
		int updated = 0;
		for (ItemRecord theirs : incoming) {
			if (!normalize(theirs)) {
				continue;
			}
			theirs.note = null;
			theirs.pinned = false;
			if (theirs.itemType != null) {
				theirs.category = ItemIdParser.category(theirs.itemType, theirs.name, theirs.lore);
			}
			for (Sighting s : theirs.sightings) {
				if (s.via == null) {
					s.via = via;
				}
			}
			ItemRecord mine = items.get(theirs.id);
			if (mine == null) {
				items.put(theirs.id, theirs);
				added++;
				continue;
			}
			boolean changed = false;
			if (theirs.lastSeen > mine.lastSeen) {
				mine.name = theirs.name;
				mine.itemType = theirs.itemType;
				mine.category = theirs.category;
				mine.lore = theirs.lore;
				mine.enchantments = theirs.enchantments;
				mine.owner = theirs.owner != null ? theirs.owner : mine.owner;
				mine.ownerUuid = theirs.ownerUuid != null ? theirs.ownerUuid : mine.ownerUuid;
				mine.lastSeen = theirs.lastSeen;
				changed = true;
			}
			if (theirs.firstSeen > 0 && theirs.firstSeen < mine.firstSeen) {
				mine.firstSeen = theirs.firstSeen;
				changed = true;
			}
			if (mine.shortCode == null && theirs.shortCode != null) {
				mine.shortCode = theirs.shortCode;
			}

			java.util.Set<String> seen = new java.util.HashSet<>();
			for (Sighting s : mine.sightings) {
				seen.add(s.key + "|" + s.first);
			}
			for (Sighting s : theirs.sightings) {
				if (seen.add(s.key + "|" + s.first)) {
					mine.sightings.add(s);
					changed = true;
				}
			}
			mine.sightings.sort(Comparator.comparingLong(s -> s.first));
			while (mine.sightings.size() > MAX_SIGHTINGS) {
				mine.sightings.remove(1);
			}

			if (mine.changes == null) {
				mine.changes = new ArrayList<>();
			}
			java.util.Set<String> known = new java.util.HashSet<>();
			for (ItemChange c : mine.changes) {
				known.add(c.dedupeKey());
			}
			for (ItemChange c : theirs.changes) {
				if (known.add(c.dedupeKey())) {
					mine.changes.add(c);
					changed = true;
				}
			}
			mine.changes.sort(Comparator.comparingLong(c -> c.at));
			while (mine.changes.size() > MAX_CHANGES) {
				mine.changes.removeFirst();
			}
			if (changed) {
				updated++;
			}
		}
		if (added > 0 || updated > 0) {
			dirty = true;
		}
		return new MergeResult(added, updated);
	}

	/** Writes one row per item to a CSV file and returns its path. */
	public Path exportCsv(Path file) throws IOException {
		Files.createDirectories(file.getParent());
		try (Writer w = Files.newBufferedWriter(file)) {
			w.write("id,short_code,owner,owner_uuid,name,category,item_type,enchantments,first_seen,last_seen,last_location,sightings,favorite,note,lore\n");
			for (ItemRecord r : all()) {
				Sighting last = r.lastSighting();
				w.write(String.join(",",
						csv(r.id), csv(r.shortCode), csv(r.owner), csv(r.ownerUuid), csv(r.name), csv(r.category), csv(r.itemType),
						csv(String.join("; ", r.enchantments)),
						csv(Format.dateTime(r.firstSeen)), csv(Format.dateTime(r.lastSeen)),
						csv(last == null ? "" : last.describe()), String.valueOf(r.sightings.size()),
						String.valueOf(r.pinned),
						csv(r.note), csv(String.join(" | ", r.lore))));
				w.write('\n');
			}
		}
		return file;
	}

	private static String csv(String value) {
		if (value == null) {
			return "";
		}
		return value.contains(",") || value.contains("\"") || value.contains("\n")
				? '"' + value.replace("\"", "\"\"") + '"'
				: value;
	}
}
