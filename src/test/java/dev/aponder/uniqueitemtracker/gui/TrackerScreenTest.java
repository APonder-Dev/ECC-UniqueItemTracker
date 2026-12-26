package dev.aponder.uniqueitemtracker.gui;

import dev.aponder.uniqueitemtracker.data.ItemDatabase.ItemRecord;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TrackerScreenTest {
	@Test
	void toolSearchCommandUsesShortCode() {
		ItemRecord withCode = new ItemRecord();
		withCode.id = "#MSLAVNM6";
		withCode.shortCode = "MSLAVNM6";
		assertEquals("/toolsearch #MSLAVNM6", TrackerScreen.toolSearchCommand(withCode));
	}

	@Test
	void buttonRowsShrinkToFitNarrowScreens() {
		assertArrayEquals(new int[] {100, 70}, TrackerScreen.fitWidths(500, 4, 100, 70));
		int[] fitted = TrackerScreen.fitWidths(304, 4, 90, 120, 130, 86);
		int total = 4 * 3;
		for (int w : fitted) {
			total += w;
		}
		assertTrue(total <= 304, "fits in 304px: " + total);
		assertArrayEquals(new int[] {0, 0}, TrackerScreen.fitWidths(2, 4, 100, 70));
	}
}
