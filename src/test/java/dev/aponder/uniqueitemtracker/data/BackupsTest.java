package dev.aponder.uniqueitemtracker.data;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class BackupsTest {
	@Test
	void oneBackupPerDayAndOnlyTheLastWeekIsKept(@TempDir Path dir) throws Exception {
		Path items = dir.resolve("items.json");
		Path backups = dir.resolve("backups");
		Files.writeString(items, "[]");
		Files.createDirectories(backups);
		Files.writeString(backups.resolve("notes.txt"), "not a backup");

		LocalDate day = LocalDate.of(2026, 11, 1);
		for (int i = 0; i < 10; i++) {
			assertNotNull(Backups.daily(items, backups, day.plusDays(i)));
		}
		assertNull(Backups.daily(items, backups, day.plusDays(9)), "second backup on the same day");

		List<String> names;
		try (Stream<Path> files = Files.list(backups)) {
			names = files.map(p -> p.getFileName().toString()).filter(n -> n.startsWith("items-")).sorted().toList();
		}
		assertEquals(Backups.KEEP, names.size());
		assertEquals("items-2026-11-04.json", names.getFirst());
		assertEquals("items-2026-11-10.json", names.getLast());
		assertEquals("not a backup", Files.readString(backups.resolve("notes.txt")));
	}

	@Test
	void nothingToBackUpBeforeTheFirstSave(@TempDir Path dir) throws Exception {
		assertNull(Backups.daily(dir.resolve("items.json"), dir.resolve("backups"), LocalDate.of(2026, 11, 4)));
	}
}
