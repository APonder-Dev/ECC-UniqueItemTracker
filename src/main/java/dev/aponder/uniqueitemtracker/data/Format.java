package dev.aponder.uniqueitemtracker.data;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

public final class Format {
	private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());
	private static final DateTimeFormatter FILE_STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss").withZone(ZoneId.systemDefault());

	private Format() {}

	public static String dateTime(long epochMillis) {
		return DATE_TIME.format(Instant.ofEpochMilli(epochMillis));
	}

	public static String fileStamp(long epochMillis) {
		return FILE_STAMP.format(Instant.ofEpochMilli(epochMillis));
	}

	/** "5m ago", "3h ago", "2d ago". */
	public static String ago(long epochMillis, long now) {
		long seconds = Math.max(0, (now - epochMillis) / 1000);
		if (seconds < 60) {
			return "just now";
		}
		if (seconds < 3600) {
			return seconds / 60 + "m ago";
		}
		if (seconds < 86400) {
			return seconds / 3600 + "h ago";
		}
		return seconds / 86400 + "d ago";
	}
}
