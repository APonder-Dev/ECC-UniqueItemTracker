package dev.aponder.uniqueitemtracker.data;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Stream;

/** One copy of items.json per day in backups/, keeping the most recent {@link #KEEP}. */
public final class Backups {
	public static final int KEEP = 7;
	private static final String PATTERN = "items-\\d{4}-\\d{2}-\\d{2}\\.json";

	private Backups() {}

	/** Copies {@code dataFile} to {@code dir} if today has no backup yet, then prunes old ones. Returns the new backup, or null. */
	public static Path daily(Path dataFile, Path dir, LocalDate today) throws IOException {
		if (!Files.exists(dataFile)) {
			return null;
		}
		Path target = dir.resolve("items-" + today + ".json");
		if (Files.exists(target)) {
			return null;
		}
		Files.createDirectories(dir);
		Files.copy(dataFile, target);
		List<Path> backups;
		try (Stream<Path> files = Files.list(dir)) {
			// ISO dates sort chronologically as text.
			backups = files.filter(p -> p.getFileName().toString().matches(PATTERN)).sorted().toList();
		}
		for (int i = 0; i < backups.size() - KEEP; i++) {
			Files.deleteIfExists(backups.get(i));
		}
		return target;
	}
}
