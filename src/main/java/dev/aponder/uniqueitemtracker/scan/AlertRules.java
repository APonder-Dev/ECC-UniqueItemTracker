package dev.aponder.uniqueitemtracker.scan;

import dev.aponder.uniqueitemtracker.data.ItemDatabase.ItemRecord;
import dev.aponder.uniqueitemtracker.data.ItemDatabase.Sighting;

import java.util.List;

/** Watchlist matching and owner-change detection, kept free of Minecraft classes so they can be unit tested. */
public final class AlertRules {
	private AlertRules() {}

	/** Watchlist entries are stored without a leading '#', so "#ABC" and "ABC" are the same entry. */
	public static String normalize(String entry) {
		return entry == null ? "" : entry.strip().replaceFirst("^#", "");
	}

	/** The entry that watches this specific item: its short code if it has one, otherwise its ID. */
	public static String itemEntry(ItemRecord r) {
		return normalize(r.shortCode != null ? r.shortCode : r.id);
	}

	public static boolean isWatching(List<String> watchlist, String entry) {
		String e = normalize(entry);
		return !e.isEmpty() && watchlist.stream().anyMatch(w -> normalize(w).equalsIgnoreCase(e));
	}

	/** Adds the entry if absent, removes it if present. Returns true if it's now being watched. */
	public static boolean toggle(List<String> watchlist, String entry) {
		String e = normalize(entry);
		if (e.isEmpty()) {
			return false;
		}
		if (watchlist.removeIf(w -> normalize(w).equalsIgnoreCase(e))) {
			return false;
		}
		watchlist.add(e);
		return true;
	}

	/**
	 * True if {@code sighting} of {@code r} should raise a watch alert: the item itself, its owner, or
	 * whoever holds it is on the watchlist. Moving it around your own inventory never alerts.
	 */
	public static boolean watched(List<String> watchlist, ItemRecord r, Sighting sighting, String me) {
		if (watchlist.isEmpty()) {
			return false;
		}
		if (me != null && sighting.key.equalsIgnoreCase("inv:" + me)) {
			return false;
		}
		return isWatching(watchlist, r.id) || (r.shortCode != null && isWatching(watchlist, r.shortCode))
				|| (r.owner != null && isWatching(watchlist, r.owner))
				|| (sighting.holder != null && isWatching(watchlist, sighting.holder));
	}

	/** True if the owner line went from one known name to a different one. */
	public static boolean ownerChanged(String before, String after) {
		return before != null && after != null && !before.equalsIgnoreCase(after);
	}
}
