package dev.aponder.uniqueitemtracker;

import java.io.IOException;
import java.nio.file.Path;

/** File operations the screens can trigger; implemented by the mod entrypoint. */
public interface TrackerActions {
	/** Spreadsheet of every item. */
	Path exportCsv() throws IOException;

	/** Share file a friend can import (your notes are left out). */
	Path exportShare() throws IOException;

	/** Merges every share file in the import folder; returns a summary for the player. */
	String importShares();

	/** Folder that holds exports, share files and the import folder. */
	Path dataDir();

	/** Opens a folder in the system file browser. */
	void openFolder(Path folder);
}
