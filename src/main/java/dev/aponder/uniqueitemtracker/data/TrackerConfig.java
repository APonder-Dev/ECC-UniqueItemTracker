package dev.aponder.uniqueitemtracker.data;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.aponder.uniqueitemtracker.UniqueItemTrackerClient;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Persistent settings, stored in config/uniqueitemtracker/config.json. */
public class TrackerConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	private transient Path path;

	/** Add a "Tracked: ..." line to the tooltip of IDed items. */
	public boolean tooltipEnabled = true;
	/** Chat message when a never-seen ID is logged. */
	public boolean announceNew = true;
	/** Log IDs inside opened chests and server GUIs. */
	public boolean scanContainers = true;
	/**
	 * Log IDs on other players, mobs, armour stands, dropped items and item frames nearby. Off by default.
	 * (Named differently from the old always-on "scanNearbyEntities" so stale configs don't switch it on.)
	 */
	public boolean trackNearby = false;
	/** Chat alert + sound when an item that was in your inventory turns up on someone else, a mob, the ground or a frame. */
	public boolean strayAlerts = true;
	/** Alert when an item's owner line changes (it was traded, sold or given away). */
	public boolean ownerAlerts = true;
	/** How alerts are shown. */
	public AlertStyle alertStyle = AlertStyle.TOAST;
	/** Item codes/IDs and player names to alert on whenever they're seen somewhere new. */
	public List<String> watchlist = new ArrayList<>();

	public enum AlertStyle {
		TOAST, CHAT, BOTH;

		public AlertStyle next() {
			return values()[(ordinal() + 1) % values().length];
		}
	}

	public static TrackerConfig load(Path path) {
		TrackerConfig config = null;
		if (Files.exists(path)) {
			try (Reader reader = Files.newBufferedReader(path)) {
				config = GSON.fromJson(reader, TrackerConfig.class);
			} catch (Exception e) {
				UniqueItemTrackerClient.LOGGER.warn("Failed to read {}, using defaults", path, e);
			}
		}
		if (config == null) {
			config = new TrackerConfig();
		}
		if (config.alertStyle == null) {
			config.alertStyle = AlertStyle.TOAST;
		}
		config.watchlist = config.watchlist == null ? new ArrayList<>()
				: new ArrayList<>(config.watchlist.stream().filter(e -> e != null && !e.isBlank()).toList());
		config.path = path;
		config.save();
		return config;
	}

	public void save() {
		if (path == null) {
			return;
		}
		try {
			Files.createDirectories(path.getParent());
			try (Writer writer = Files.newBufferedWriter(path)) {
				GSON.toJson(this, writer);
			}
		} catch (IOException e) {
			UniqueItemTrackerClient.LOGGER.warn("Failed to save {}", path, e);
		}
	}
}
