package dev.aponder.uniqueitemtracker.scan;

import dev.aponder.uniqueitemtracker.data.ItemDatabase.ItemRecord;
import dev.aponder.uniqueitemtracker.data.ItemDatabase.Sighting;

/** Decides when an item that used to be in your inventory has turned up somewhere it shouldn't be. */
public final class StrayAlerts {
	/**
	 * Dropping an item or putting it in a frame yourself puts it on the ground / in a frame moments
	 * after it was in your inventory; only alert when it has been out of your hands longer than this.
	 */
	static final long OWN_DROP_GRACE_MS = 30_000;
	/** A dropped item moving this far or less (water, slopes) is drifting, not turning up somewhere new. */
	static final int DRIFT_BLOCKS = 4;

	private StrayAlerts() {}

	/**
	 * Called when {@code sighting} was just added to {@code record}'s history (not for refreshes of
	 * the same place). Returns a description of where the item turned up, or null for no alert.
	 */
	public static String check(ItemRecord record, Sighting sighting, String me, long now) {
		String key = sighting.key;
		// Your own inventory, and chests, which may well be your own storage.
		if (key.startsWith("inv:") || key.startsWith("container:")) {
			return null;
		}
		if (sighting.holder != null && sighting.holder.equalsIgnoreCase(me)) {
			return null;
		}
		long lastInMyInventory = lastInInventory(record, me, sighting);
		if (lastInMyInventory < 0) {
			// Never yours.
			return null;
		}
		boolean leftByMe = key.startsWith("ground:") || key.startsWith("frame:");
		if (leftByMe && now - lastInMyInventory < OWN_DROP_GRACE_MS) {
			return null;
		}
		Sighting previous = previous(record, sighting);
		if (key.startsWith("ground:") && previous != null && previous.key.startsWith("ground:") && near(previous, sighting)) {
			// Already on the ground and just drifted a little (water, slopes): not a new place.
			return null;
		}
		return sighting.describe();
	}

	private static Sighting previous(ItemRecord record, Sighting current) {
		int i = record.sightings.indexOf(current);
		return i > 0 ? record.sightings.get(i - 1) : null;
	}

	private static boolean near(Sighting a, Sighting b) {
		if (a.x == null || b.x == null || !java.util.Objects.equals(a.dimension, b.dimension)) {
			return false;
		}
		return Math.abs(a.x - b.x) <= DRIFT_BLOCKS && Math.abs(a.y - b.y) <= DRIFT_BLOCKS && Math.abs(a.z - b.z) <= DRIFT_BLOCKS;
	}

	/** When the item was last in {@code me}'s inventory, ignoring the sighting being checked; -1 if never. */
	static long lastInInventory(ItemRecord record, String me, Sighting exclude) {
		String myKey = "inv:" + me;
		long last = -1;
		for (Sighting s : record.sightings) {
			if (s != exclude && s.key.equalsIgnoreCase(myKey)) {
				last = Math.max(last, s.last);
			}
		}
		return last;
	}
}
