package dev.aponder.uniqueitemtracker.gui;

import dev.aponder.uniqueitemtracker.TrackerActions;
import dev.aponder.uniqueitemtracker.UniqueItemTrackerClient;
import dev.aponder.uniqueitemtracker.compat.ClientScreens;
import dev.aponder.uniqueitemtracker.data.TrackerConfig;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Toggles for every tracking option, plus export / share / import. */
public class SettingsScreen extends Screen {
	private static final int BUTTON_WIDTH = 304;
	private static final int ROW = 24;

	private final Screen parent;
	private final TrackerConfig config;
	private final TrackerActions actions;
	private String status;
	private int statusColor = 0xFF55FF55;

	public SettingsScreen(Screen parent, TrackerConfig config, TrackerActions actions) {
		super(Component.translatable("settings.uniqueitemtracker.title"));
		this.parent = parent;
		this.config = config;
		this.actions = actions;
	}

	@Override
	protected void init() {
		int x = (width - BUTTON_WIDTH) / 2;
		int half = (BUTTON_WIDTH - 4) / 2;
		int right = x + half + 4;
		int y = 40;

		toggle(x, y, half, "settings.uniqueitemtracker.tooltip_name", "settings.uniqueitemtracker.tooltip_desc",
				() -> config.tooltipEnabled, v -> config.tooltipEnabled = v);
		toggle(right, y, half, "settings.uniqueitemtracker.announce_name", "settings.uniqueitemtracker.announce_desc",
				() -> config.announceNew, v -> config.announceNew = v);
		y += ROW;
		toggle(x, y, half, "settings.uniqueitemtracker.lostalerts_name", "settings.uniqueitemtracker.lostalerts_desc",
				() -> config.strayAlerts, v -> config.strayAlerts = v);
		toggle(right, y, half, "settings.uniqueitemtracker.owneralerts_name", "settings.uniqueitemtracker.owneralerts_desc",
				() -> config.ownerAlerts, v -> config.ownerAlerts = v);
		y += ROW;
		toggle(x, y, half, "settings.uniqueitemtracker.containers_name", "settings.uniqueitemtracker.containers_desc",
				() -> config.scanContainers, v -> config.scanContainers = v);
		toggle(right, y, half, "settings.uniqueitemtracker.nearby_name", "settings.uniqueitemtracker.nearby_desc",
				() -> config.trackNearby, v -> config.trackNearby = v);
		y += ROW;
		addRenderableWidget(Button.builder(alertStyleLabel(), b -> {
					config.alertStyle = config.alertStyle.next();
					config.save();
					b.setMessage(alertStyleLabel());
				})
				.bounds(x, y, BUTTON_WIDTH, 20)
				.tooltip(Tooltip.create(Component.translatable("settings.uniqueitemtracker.alert_style_desc")))
				.build());
		y += ROW + 12;

		addRenderableWidget(Button.builder(Component.translatable("settings.uniqueitemtracker.export_csv"),
						b -> run(() -> I18n.get("settings.uniqueitemtracker.export_csv_done", actions.exportCsv().getFileName())))
				.bounds(x, y, half, 20)
				.tooltip(Tooltip.create(Component.translatable("settings.uniqueitemtracker.export_csv_tooltip")))
				.build());
		addRenderableWidget(Button.builder(Component.translatable("settings.uniqueitemtracker.export_share"),
						b -> run(() -> I18n.get("settings.uniqueitemtracker.export_share_done", actions.exportShare().getFileName())))
				.bounds(x + half + 4, y, half, 20)
				.tooltip(Tooltip.create(Component.translatable("settings.uniqueitemtracker.export_share_tooltip")))
				.build());
		y += ROW;
		addRenderableWidget(Button.builder(Component.translatable("settings.uniqueitemtracker.import_shares"), b -> run(actions::importShares))
				.bounds(x, y, half, 20)
				.tooltip(Tooltip.create(Component.translatable("settings.uniqueitemtracker.import_shares_tooltip")))
				.build());
		addRenderableWidget(Button.builder(Component.translatable("settings.uniqueitemtracker.open_folder"), b -> {
					Path folder = actions.dataDir();
					actions.openFolder(folder);
					setStatus(I18n.get("settings.uniqueitemtracker.open_folder_status"), false);
				})
				.bounds(x + half + 4, y, half, 20)
				.tooltip(Tooltip.create(Component.translatable("settings.uniqueitemtracker.open_folder_tooltip")))
				.build());

		addRenderableWidget(Button.builder(Component.translatable("settings.uniqueitemtracker.done"), b -> onClose())
				.bounds((width - 100) / 2, height - 28, 100, 20).build());
	}

	private void toggle(int x, int y, int w, String labelKey, String tooltipKey, BooleanSupplier get, Consumer<Boolean> set) {
		Button button = Button.builder(toggleLabel(labelKey, get.getAsBoolean()), b -> {
			set.accept(!get.getAsBoolean());
			config.save();
			b.setMessage(toggleLabel(labelKey, get.getAsBoolean()));
		}).bounds(x, y, w, 20).tooltip(Tooltip.create(Component.translatable(tooltipKey))).build();
		addRenderableWidget(button);
	}

	private Component alertStyleLabel() {
		return Component.literal(I18n.get("settings.uniqueitemtracker.alert_style_name") + ": "
				+ I18n.get("settings.uniqueitemtracker.alert_style_" + config.alertStyle.name().toLowerCase(java.util.Locale.ROOT)));
	}

	private static Component toggleLabel(String labelKey, boolean on) {
		return Component.literal(I18n.get(labelKey) + ": " + I18n.get(on ? "settings.uniqueitemtracker.on" : "settings.uniqueitemtracker.off"));
	}

	private interface Action {
		String run() throws Exception;
	}

	private void run(Action action) {
		try {
			setStatus(action.run(), false);
		} catch (Exception e) {
			UniqueItemTrackerClient.LOGGER.warn("Settings action failed", e);
			setStatus(I18n.get("settings.uniqueitemtracker.failed", e.getMessage()), true);
		}
	}

	private void setStatus(String text, boolean error) {
		status = text;
		statusColor = error ? 0xFFFF5555 : 0xFF55FF55;
	}

	// 26.4 dropped the mouse/partial-tick parameters (they're on the graphics object now).
	//? if >=26.4 {
	/*@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		super.extractRenderState(graphics);
	*///?} else {
	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		super.extractRenderState(graphics, mouseX, mouseY, partialTick);
	//?}
		graphics.centeredText(font, title, width / 2, 14, 0xFFFFAA00);
		graphics.centeredText(font, I18n.get("settings.uniqueitemtracker.section_tracking"), width / 2, 28, 0xFFAAAAAA);
		graphics.centeredText(font, I18n.get("settings.uniqueitemtracker.section_data"), width / 2, 40 + ROW * 4 + 1, 0xFFAAAAAA);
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
