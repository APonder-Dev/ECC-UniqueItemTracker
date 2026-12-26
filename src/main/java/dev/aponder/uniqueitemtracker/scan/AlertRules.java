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
	 * whoever holds it is on the watchlist. Moving it around your own inventory never alerts, and
	 * neither does putting it in a chest, dropping it or framing it yourself.
	 */
	public static boolean watched(List<String> watchlist, ItemRecord r, Sighting sighting, String me, long now) {
		if (watchlist.isEmpty()) {
			return false;
		}
		if (me != null && sighting.key.equalsIgnoreCase("inv:" + me)) {
			return false;
		}
		if (me != null && placedByMe(r, sighting, me, now)) {
			return false;
		}
		return isWatching(watchlist, r.id) || (r.shortCode != null && isWatching(watchlist, r.shortCode))
				|| (r.owner != null && isWatching(watchlist, r.owner))
				|| (sighting.holder != null && isWatching(watchlist, sighting.holder));
	}

	/** It turned up in a chest, on the ground or in a frame within moments of leaving your inventory. */
	private static boolean placedByMe(ItemRecord r, Sighting sighting, String me, long now) {
		String key = sighting.key;
		if (!key.startsWith("container:") && !key.startsWith("ground:") && !key.startsWith("frame:")) {
			return false;
		}
		long lastInMine = StrayAlerts.lastInInventory(r, me, sighting);
		return lastInMine >= 0 && now - lastInMine < StrayAlerts.OWN_DROP_GRACE_MS;
	}

	/** True if the owner line went from one known name to a different one. */
	public static boolean ownerChanged(String before, String after) {
		return before != null && after != null && !before.equalsIgnoreCase(after);
	}
}
