package dev.aponder.uniqueitemtracker.parse;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Works out how an item changed between two sightings: "(BOOST) II -> (BOOST) III",
 * "Fortune III -> Fortune IV", or lines that were added or removed.
 */
public final class LoreDiff {
	/** A trailing level such as "III", "4", "+2" or "x3", which is what usually changes on an upgrade. */
	private static final Pattern TRAILING_LEVEL = Pattern.compile("(?:^|\\s+)(?:[+x]?\\d[\\d,.]*|[IVXLCDM]+)\\s*$");
	private static final Pattern UUID_LINE = Pattern.compile(
			"[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}", Pattern.CASE_INSENSITIVE);

	/** One change: {@code from} is null for an added line, {@code to} null for a removed one. */
	public record Change(String from, String to) {
		public String describe() {
			if (from == null) {
				return "Added " + to;
			}
			if (to == null) {
				return "Removed " + from;
			}
			return from + " → " + to;
		}
	}

	private LoreDiff() {}

	/**
	 * Lines that differ, pairing a removed line with an added one that only differs in its level.
	 * Lines in {@code ignore} (owner names, ID lines) are skipped; owner changes are tracked separately.
	 */
	public static List<Change> diff(List<String> before, List<String> after, List<String> ignore) {
		List<String> removed = filtered(before, ignore);
		List<String> added = filtered(after, ignore);
		// Drop lines present in both (as a multiset, so duplicated lines are handled).
		for (Iterator<String> it = removed.iterator(); it.hasNext(); ) {
			if (added.remove(it.next())) {
				it.remove();
			}
		}

		List<Change> changes = new ArrayList<>();
		for (Iterator<String> it = removed.iterator(); it.hasNext(); ) {
			String old = it.next();
			String base = base(old);
			if (base.isEmpty()) {
				continue;
			}
			for (Iterator<String> nit = added.iterator(); nit.hasNext(); ) {
				String now = nit.next();
				if (base.equals(base(now))) {
					changes.add(new Change(old, now));
					nit.remove();
					it.remove();
					break;
				}
			}
		}
		for (String old : removed) {
			changes.add(new Change(old, null));
		}
		for (String now : added) {
			changes.add(new Change(null, now));
		}
		return changes;
	}

	private static List<String> filtered(List<String> lines, List<String> ignore) {
		List<String> out = new ArrayList<>();
		if (lines == null) {
			return out;
		}
		for (String line : lines) {
			String clean = line.strip();
			if (clean.isEmpty() || UUID_LINE.matcher(clean).find() || clean.toLowerCase(Locale.ROOT).contains("unique id")) {
				continue;
			}
			boolean skip = false;
			for (String ig : ignore) {
				if (ig != null && clean.equalsIgnoreCase(ig)) {
					skip = true;
					break;
				}
			}
			if (!skip) {
				out.add(clean);
			}
		}
		return out;
	}

	/** "(BOOST) III" -> "(boost)", "Fortune IV" -> "fortune". */
	static String base(String line) {
		return TRAILING_LEVEL.matcher(line).replaceFirst("").strip().toLowerCase(Locale.ROOT);
	}
}
