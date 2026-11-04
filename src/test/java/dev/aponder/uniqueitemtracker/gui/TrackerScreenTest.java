package dev.aponder.uniqueitemtracker.gui;

import dev.aponder.uniqueitemtracker.data.ItemDatabase.ItemRecord;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TrackerScreenTest {
	@Test
	void toolSearchCommandUsesShortCode() {
		ItemRecord withCode = new ItemRecord();
		withCode.id = "#MSLAVNM6";
		withCode.shortCode = "MSLAVNM6";
		assertEquals("/toolsearch #MSLAVNM6", TrackerScreen.toolSearchCommand(withCode));
	}
}
