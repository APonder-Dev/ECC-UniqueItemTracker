package dev.aponder.uniqueitemtracker;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Toggles for every tracking option, plus export / share / import. */
public class SettingsScreen extends Screen {
	private static final int BUTTON_WIDTH = 220;
	private static final int ROW = 24;

	private final Screen parent;
	private final TrackerConfig config;
	private final TrackerActions actions;
	private String status;
	private int statusColor = 0xFF55FF55;

	public SettingsScreen(Screen parent, TrackerConfig config, TrackerActions actions) {
		super(Component.literal("Unique Item Tracker Settings"));
		this.parent = parent;
		this.config = config;
		this.actions = actions;
	}

	@Override
	protected void init() {
		int x = (width - BUTTON_WIDTH) / 2;
		int y = 40;

		toggle(x, y, "Tooltip line", "Adds first-seen / sightings info to tracked items' tooltips.",
				() -> config.tooltipEnabled, v -> config.tooltipEnabled = v);
		y += ROW;
		toggle(x, y, "New item alerts", "Chat message when a never-seen item is logged.",
				() -> config.announceNew, v -> config.announceNew = v);
		y += ROW;
		toggle(x, y, "Lost item alerts", "Chat alert + sound when an item that was in your inventory turns up on someone else,"
				+ " a mob, the ground or an item frame. Needs nearby tracking on.",
				() -> config.strayAlerts, v -> config.strayAlerts = v);
		y += ROW;
		toggle(x, y, "Track opened containers", "Log items in chests and server menus you open.",
				() -> config.scanContainers, v -> config.scanContainers = v);
		y += ROW;
		toggle(x, y, "Track nearby", "Log items on nearby players, mobs, armour stands, dropped items and item frames.",
				() -> config.trackNearby, v -> config.trackNearby = v);
		y += ROW + 12;

		int half = (BUTTON_WIDTH - 4) / 2;
		addRenderableWidget(Button.builder(Component.literal("Export CSV"), b -> run(() -> "Exported " + actions.exportCsv().getFileName()))
				.bounds(x, y, half, 20)
				.tooltip(Tooltip.create(Component.literal("Spreadsheet of every item, saved in the mod's folder.")))
				.build());
		addRenderableWidget(Button.builder(Component.literal("Export share file"), b -> run(() -> "Saved " + actions.exportShare().getFileName()
						+ " - send it to a friend"))
				.bounds(x + half + 4, y, half, 20)
				.tooltip(Tooltip.create(Component.literal("A file a friend can import to merge your list into theirs. Your notes are not included.")))
				.build());
		y += ROW;
		addRenderableWidget(Button.builder(Component.literal("Import shared files"), b -> run(actions::importShares))
				.bounds(x, y, half, 20)
				.tooltip(Tooltip.create(Component.literal("Merges every share file in the 'import' folder into your list.")))
				.build());
		addRenderableWidget(Button.builder(Component.literal("Open folder"), b -> {
					Path folder = actions.dataDir();
					actions.openFolder(folder);
					setStatus("Put friends' share files in the 'import' folder", false);
				})
				.bounds(x + half + 4, y, half, 20)
				.tooltip(Tooltip.create(Component.literal("Opens the mod's folder: exports, share files and the 'import' folder.")))
				.build());

		addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose())
				.bounds((width - 100) / 2, height - 28, 100, 20).build());
	}

	private void toggle(int x, int y, String label, String tooltip, BooleanSupplier get, Consumer<Boolean> set) {
		Button button = Button.builder(toggleLabel(label, get.getAsBoolean()), b -> {
			set.accept(!get.getAsBoolean());
			config.save();
			b.setMessage(toggleLabel(label, get.getAsBoolean()));
		}).bounds(x, y, BUTTON_WIDTH, 20).tooltip(Tooltip.create(Component.literal(tooltip))).build();
		addRenderableWidget(button);
	}

	private static Component toggleLabel(String label, boolean on) {
		return Component.literal(label + ": " + (on ? "§aON" : "§cOFF"));
	}

	private interface Action {
		String run() throws Exception;
	}

	private void run(Action action) {
		try {
			setStatus(action.run(), false);
		} catch (Exception e) {
			UniqueItemTrackerClient.LOGGER.warn("Settings action failed", e);
			setStatus("Failed: " + e.getMessage(), true);
		}
	}

	private void setStatus(String text, boolean error) {
		status = text;
		statusColor = error ? 0xFFFF5555 : 0xFF55FF55;
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		super.extractRenderState(graphics, mouseX, mouseY, partialTick);
		graphics.centeredText(font, title, width / 2, 14, 0xFFFFAA00);
		graphics.centeredText(font, "Tracking", width / 2, 28, 0xFFAAAAAA);
		graphics.centeredText(font, "Data", width / 2, 40 + ROW * 5 + 1, 0xFFAAAAAA);
		if (status != null) {
			graphics.centeredText(font, font.plainSubstrByWidth(status, width - 16), width / 2, height - 44, statusColor);
		}
	}

	@Override
	public void onClose() {
		ClientScreens.set(minecraft, parent);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
