package dev.aponder.uniqueitemtracker.gui;

import dev.aponder.uniqueitemtracker.TrackerActions;
import dev.aponder.uniqueitemtracker.compat.ClientScreens;
import dev.aponder.uniqueitemtracker.data.Format;
import dev.aponder.uniqueitemtracker.data.ItemDatabase;
import dev.aponder.uniqueitemtracker.data.ItemDatabase.ItemRecord;
import dev.aponder.uniqueitemtracker.data.ItemDatabase.Sighting;
import dev.aponder.uniqueitemtracker.data.TrackerConfig;
import dev.aponder.uniqueitemtracker.parse.ItemIdParser;
import dev.aponder.uniqueitemtracker.scan.AlertRules;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import com.mojang.blaze3d.platform.InputConstants;
//? if >=1.21.11 {
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
//?}
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.IntConsumer;

/** Searchable browser for every tracked ID: list on the left, details and history on the right. */
public class TrackerScreen extends Screen {
	private static final int PAD = 8;
	private static final int TOP = 50;
	private static final int ROW_HEIGHT = 24;
	private static final int BOTTOM = 30;
	private static final int BUTTON_WIDTH = 86;
	private static final int FILTER_WIDTH = 130;
	private static final int PLAYER_WIDTH = 120;
	private static final int POPUP_ROW = 12;
	private static final int MIN_SEARCH_WIDTH = 90;
	private static final int POPUP_WIDTH = 170;
	/** Ticks a delete button stays armed waiting for the confirming click. */
	private static final int CONFIRM_TICKS = 60;

	private static final int PANEL_BG = 0xB0000000;
	private static final int PANEL_BORDER = 0xFF555555;
	private static final int ROW_HOVER = 0x30FFFFFF;
	private static final int ROW_SELECTED = 0x50FFFFFF;
	private static final int TEXT = 0xFFFFFFFF;
	private static final int MUTED = 0xFFAAAAAA;
	private static final int DIM = 0xFF777777;
	private static final int TITLE = 0xFFFFAA00;

	private enum Filter {
		ALL("gui.uniqueitemtracker.filter_all", null, false),
		FAVORITES("gui.uniqueitemtracker.filter_favorites", null, true),
		TOOLS("gui.uniqueitemtracker.filter_tools", "Tool", false),
		WEAPONS("gui.uniqueitemtracker.filter_weapons", "Weapon", false),
		ARMOUR("gui.uniqueitemtracker.filter_armour", "Armour", false),
		MISSION_CRYSTALS("gui.uniqueitemtracker.filter_mission_crystals", ItemIdParser.MISSION_CRYSTAL, false),
		ITEMS("gui.uniqueitemtracker.filter_items", "Item", false);

		final String labelKey;
		final String category;
		final boolean favoritesOnly;

		Filter(String labelKey, String category, boolean favoritesOnly) {
			this.labelKey = labelKey;
			this.category = category;
			this.favoritesOnly = favoritesOnly;
		}

		String label() {
			return I18n.get(labelKey);
		}
	}

	private enum Sort {
		LAST_SEEN("gui.uniqueitemtracker.sort_last_seen"), FIRST_SEEN("gui.uniqueitemtracker.sort_first_seen"),
		NAME("gui.uniqueitemtracker.sort_name"), SIGHTINGS("gui.uniqueitemtracker.sort_sightings");

		final String labelKey;

		Sort(String labelKey) {
			this.labelKey = labelKey;
		}

		String label() {
			return I18n.get(labelKey);
		}
	}

	private final ItemDatabase db;
	private final TrackerConfig config;
	private final TrackerActions actions;
	private final String initialQuery;
	private String pendingSelectId;
	private final Map<String, ItemStack> icons = new HashMap<>();

	private EditBox search;
	/** Your note on the selected item, shown at the top of the details panel. */
	private EditBox noteBox;
	/** Item whose note the box is showing; typing saves to this one. */
	private String noteBoxId;
	private Button filterButton;
	private Button sortButton;
	private SimpleDropdown filterDropdown;
	private SimpleDropdown sortDropdown;
	private Button playerButton;
	/** Only show items owned by or last seen with this player; null for everyone. */
	private String playerFilter;
	private boolean playerPopupOpen;
	private List<Map.Entry<String, Integer>> popupPlayers = List.of();
	private double popupScroll;
	private Button copyButton;
	private Button favoriteButton;
	private Button watchButton;
	private Button deleteButton;
	private Button deleteShownButton;
	/** Which delete button is waiting for its confirming second click, and until which tick. */
	private Button armedButton;
	private int armedUntil;
	private Filter filter = Filter.ALL;
	private Sort sort = Sort.LAST_SEEN;

	private List<ItemRecord> results = List.of();
	private String selectedId;
	private double listScroll;
	private double detailScroll;
	private int ticks;
	private int lastDbSize = -1;
	private String status;
	private int statusTicks;

	public TrackerScreen(ItemDatabase db, TrackerConfig config, TrackerActions actions, String initialQuery) {
		this(db, config, actions, initialQuery, null);
	}

	/** @param selectId item to select (and scroll to) when the screen first opens, e.g. from the look-up key */
	public TrackerScreen(ItemDatabase db, TrackerConfig config, TrackerActions actions, String initialQuery, String selectId) {
		super(Component.translatable("gui.uniqueitemtracker.title"));
		this.db = db;
		this.config = config;
		this.actions = actions;
		this.initialQuery = initialQuery == null ? "" : initialQuery;
		this.pendingSelectId = selectId;
	}

	@Override
	protected void init() {
		String query = search != null ? search.getValue() : initialQuery;
		// On narrow screens (e.g. GUI scale 3 at 1280x720) the buttons shrink so nothing overlaps.
		int[] top = fitWidths(width - PAD * 2, 4, MIN_SEARCH_WIDTH, PLAYER_WIDTH, FILTER_WIDTH, BUTTON_WIDTH);
		int playerWidth = top[1];
		int filterWidth = top[2];
		int sortWidth = top[3];
		int searchWidth = width - PAD * 2 - (playerWidth + 4) - (filterWidth + 4) - (sortWidth + 4);
		search = new EditBox(font, PAD, 22, searchWidth, 20, Component.literal("Search"));
		search.setHint(Component.translatable("gui.uniqueitemtracker.search_hint"));
		search.setMaxLength(100);
		search.setValue(query);
		search.setResponder(text -> {
			listScroll = 0;
			refresh();
		});
		addRenderableWidget(search);

		playerButton = addRenderableWidget(Button.builder(playerLabel(), b -> togglePlayerPopup())
				.bounds(PAD + searchWidth + 4, 22, playerWidth, 20).build());
		playerPopupOpen = false;

		filterButton = addRenderableWidget(Button.builder(Component.translatable("gui.uniqueitemtracker.show_label", filter.label()), b -> filterDropdown.toggle())
				.bounds(PAD + searchWidth + 4 + playerWidth + 4, 22, filterWidth, 20).build());
		filterDropdown = new SimpleDropdown(filterButton, 150, filterLabels());

		sortButton = addRenderableWidget(Button.builder(Component.translatable("gui.uniqueitemtracker.sort_label", sort.label()), b -> sortDropdown.toggle())
				.bounds(PAD + searchWidth + 4 + playerWidth + 4 + filterWidth + 4, 22, sortWidth, 20).build());
		sortDropdown = new SimpleDropdown(sortButton, 110, sortLabels());

		int buttonY = height - BOTTOM + 6;
		// Copy, Delete, Delete shown on the left; Settings, Done on the right; at least 8px between the groups.
		int[] bottom = fitWidths(width - PAD * 2 - 4, 4, 100, 70, 100, 70, 80);
		copyButton = addRenderableWidget(Button.builder(Component.translatable("gui.uniqueitemtracker.copy"), b -> copySelectedId())
				.bounds(PAD, buttonY, bottom[0], 20).build());
		deleteButton = addRenderableWidget(Button.builder(Component.translatable("gui.uniqueitemtracker.delete"), b -> deleteSelected())
				.bounds(PAD + bottom[0] + 4, buttonY, bottom[1], 20).build());
		deleteShownButton = addRenderableWidget(Button.builder(Component.translatable("gui.uniqueitemtracker.delete_shown"), b -> {
			if (confirm(b)) {
				deleteShown();
			}
		}).bounds(PAD + bottom[0] + 4 + bottom[1] + 4, buttonY, bottom[2], 20).build());
		armedButton = null;
		addRenderableWidget(Button.builder(Component.translatable("gui.uniqueitemtracker.settings"), b ->
						ClientScreens.set(minecraft, new SettingsScreen(this, config, actions)))
				.bounds(width - PAD - bottom[4] - 4 - bottom[3], buttonY, bottom[3], 20).build());
		addRenderableWidget(Button.builder(Component.translatable("gui.uniqueitemtracker.done"), b -> onClose())
				.bounds(width - PAD - bottom[4], buttonY, bottom[4], 20).build());

		favoriteButton = addRenderableWidget(Button.builder(favoriteLabel(false), b -> toggleFavorite())
				.bounds(detailRight() - 22, panelTop() + 4, 18, 18)
				.tooltip(Tooltip.create(Component.translatable("gui.uniqueitemtracker.favorite_tooltip"))).build());
		watchButton = addRenderableWidget(Button.builder(watchLabel(false), b -> toggleWatch())
				.bounds(detailRight() - 42, panelTop() + 4, 18, 18)
				.tooltip(Tooltip.create(Component.translatable("gui.uniqueitemtracker.watch_tooltip"))).build());

		noteBox = new EditBox(font, detailLeft() + 6, panelTop() + 30, detailRight() - detailLeft() - 12, 16, Component.literal("Note"));
		noteBox.setHint(Component.translatable("gui.uniqueitemtracker.note_hint"));
		noteBox.setMaxLength(200);
		noteBox.setResponder(text -> {
			if (noteBoxId != null) {
				db.setNote(noteBoxId, text);
			}
		});
		addRenderableWidget(noteBox);
		noteBoxId = null;

		setInitialFocus(search);
		refresh();
		if (pendingSelectId != null) {
			int index = indexOf(pendingSelectId);
			if (index >= 0) {
				selectIndex(index);
			}
			pendingSelectId = null;
		}
	}

	@Override
	public void tick() {
		ticks++;
		if (statusTicks > 0) {
			statusTicks--;
		}
		if (armedButton != null && ticks > armedUntil) {
			disarm();
		}
		// The scanner keeps logging while the screen is open; pick up new IDs and fresh sightings.
		if (db.size() != lastDbSize || ticks % 40 == 0) {
			refresh();
		}
	}

	private void refresh() {
		lastDbSize = db.size();
		String query = search == null ? "" : search.getValue().strip();
		List<ItemRecord> list = new ArrayList<>(query.isEmpty() ? db.all() : db.search(query));
		if (filter.category != null) {
			list.removeIf(r -> !filter.category.equals(r.category));
		}
		if (filter.favoritesOnly) {
			list.removeIf(r -> !r.pinned);
		}
		if (playerFilter != null) {
			list.removeIf(r -> !ItemDatabase.involvesPlayer(r, playerFilter));
		}
		switch (sort) {
			case LAST_SEEN -> list.sort(Comparator.comparingLong((ItemRecord r) -> r.lastSeen).reversed());
			case FIRST_SEEN -> list.sort(Comparator.comparingLong((ItemRecord r) -> r.firstSeen).reversed());
			case NAME -> list.sort(Comparator.comparing((ItemRecord r) -> r.name == null ? "" : r.name.toLowerCase(Locale.ROOT)));
			case SIGHTINGS -> list.sort(Comparator.comparingInt((ItemRecord r) -> r.sightings.size()).reversed());
		}
		results = list;
		if (selectedId != null && results.stream().noneMatch(r -> r.id.equals(selectedId))) {
			selectedId = null;
		}
		if (selectedId == null && !results.isEmpty()) {
			selectedId = results.getFirst().id;
		}
		listScroll = clamp(listScroll, maxListScroll());
		syncNoteBox();
		updateButtons();
	}

	/** Points the note box at the selected item (without overwriting what's being typed). */
	private void syncNoteBox() {
		if (noteBox == null) {
			return;
		}
		ItemRecord r = selectedId == null ? null : db.get(selectedId);
		//? if >=26.4 {
		/*noteBox.setVisible(r != null);*/
		//?} else
		noteBox.visible = r != null;
		String id = r == null ? null : r.id;
		if (!java.util.Objects.equals(id, noteBoxId)) {
			noteBoxId = null;
			noteBox.setValue(r == null || r.note == null ? "" : r.note);
			noteBox.moveCursorToStart(false);
			noteBoxId = id;
		}
	}

	private void updateButtons() {
		if (copyButton == null) {
			return;
		}
		ItemRecord selected = selectedId == null ? null : db.get(selectedId);
		copyButton.active = selected != null && selected.shortCode != null;
		favoriteButton.active = selected != null;
		favoriteButton.setMessage(favoriteLabel(selected != null && selected.pinned));
		watchButton.active = selected != null;
		watchButton.setMessage(watchLabel(selected != null && AlertRules.isWatching(config.watchlist, AlertRules.itemEntry(selected))));
		deleteButton.active = selectedId != null;
		deleteShownButton.active = !results.isEmpty();
		if (armedButton == null) {
			deleteShownButton.setMessage(results.size() == db.size()
					? Component.translatable("gui.uniqueitemtracker.delete_all")
					: Component.translatable("gui.uniqueitemtracker.delete_shown_count", results.size()));
		}
	}

	// ---- layout ----

	/**
	 * The given widths, shrunk in proportion if they don't fit side by side (with {@code gap} between
	 * each) in {@code available}; unchanged if they do.
	 */
	static int[] fitWidths(int available, int gap, int... widths) {
		int total = 0;
		for (int w : widths) {
			total += w;
		}
		int room = available - gap * (widths.length - 1);
		int[] out = widths.clone();
		if (total > room) {
			double scale = Math.max(0, room) / (double) total;
			for (int i = 0; i < out.length; i++) {
				out[i] = (int) (widths[i] * scale);
			}
		}
		return out;
	}

	private int listLeft() {
		return PAD;
	}

	private int listRight() {
		return PAD + (width - PAD * 3) * 11 / 20;
	}

	private int detailLeft() {
		return listRight() + PAD;
	}

	private int detailRight() {
		return width - PAD;
	}

	private int panelTop() {
		return TOP;
	}

	private int panelBottom() {
		return height - BOTTOM;
	}

	private double maxListScroll() {
		return Math.max(0, results.size() * ROW_HEIGHT - (panelBottom() - panelTop() - 2));
	}

	private static double clamp(double value, double max) {
		return Math.max(0, Math.min(value, max));
	}

	// ---- rendering ----

	// 26.4 dropped the mouse/partial-tick parameters; the mouse position is on the graphics object now.
	//? if >=26.4 {
	/*@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		super.extractRenderState(graphics);
		int mouseX = graphics.mouseX();
		int mouseY = graphics.mouseY();
	*///?} else {
	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		super.extractRenderState(graphics, mouseX, mouseY, partialTick);
	//?}

		graphics.text(font, I18n.get("gui.uniqueitemtracker.title"), PAD, 8, TITLE, true);
		String count = results.size() == db.size()
				? I18n.get("gui.uniqueitemtracker.count_all", db.size())
				: I18n.get("gui.uniqueitemtracker.count_filtered", results.size(), db.size());
		graphics.text(font, count, width - PAD - font.width(count), 8, MUTED, true);

		drawPanel(graphics, listLeft(), panelTop(), listRight(), panelBottom());
		drawPanel(graphics, detailLeft(), panelTop(), detailRight(), panelBottom());
		drawList(graphics, mouseX, mouseY);
		drawDetails(graphics);
		if (playerPopupOpen || filterDropdown.open || sortDropdown.open) {
			// Above the list's item icons. No stratum system pre-1.21.11; draw order already does it.
			//? if >=1.21.11
			graphics.nextStratum();
			if (playerPopupOpen) {
				drawPlayerPopup(graphics, mouseX, mouseY);
			}
			filterDropdown.draw(graphics, mouseX, mouseY, filter.ordinal());
			sortDropdown.draw(graphics, mouseX, mouseY, sort.ordinal());
		}

		if (status != null && statusTicks > 0) {
			String text = font.plainSubstrByWidth(status, width / 2);
			graphics.text(font, text, (width - font.width(text)) / 2, 8, 0xFF55FF55, true);
		}
	}

	private static void drawPanel(GuiGraphicsExtractor graphics, int x0, int y0, int x1, int y1) {
		graphics.fill(x0, y0, x1, y1, PANEL_BG);
		graphics.outline(x0, y0, x1 - x0, y1 - y0, PANEL_BORDER);
	}

	private void drawList(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		int x0 = listLeft() + 1;
		int x1 = listRight() - 1;
		int y0 = panelTop() + 1;
		int y1 = panelBottom() - 1;

		if (results.isEmpty()) {
			String msg = db.size() == 0 ? I18n.get("gui.uniqueitemtracker.empty_none_logged") : I18n.get("gui.uniqueitemtracker.empty_no_match");
			String hint = db.size() == 0 ? I18n.get("gui.uniqueitemtracker.empty_none_logged_hint") : I18n.get("gui.uniqueitemtracker.empty_no_match_hint");
			int cx = (x0 + x1) / 2;
			graphics.centeredText(font, msg, cx, (y0 + y1) / 2 - 10, TEXT);
			graphics.centeredText(font, hint, cx, (y0 + y1) / 2 + 2, DIM);
			return;
		}

		boolean scrollbar = maxListScroll() > 0;
		int rowRight = scrollbar ? x1 - 5 : x1;
		long now = System.currentTimeMillis();

		graphics.enableScissor(x0, y0, x1, y1);
		int first = (int) (listScroll / ROW_HEIGHT);
		for (int i = first; i < results.size(); i++) {
			int y = y0 + i * ROW_HEIGHT - (int) listScroll;
			if (y > y1) {
				break;
			}
			ItemRecord r = results.get(i);
			boolean hovered = mouseX >= x0 && mouseX < rowRight && mouseY >= Math.max(y, y0) && mouseY < Math.min(y + ROW_HEIGHT, y1);
			if (r.id.equals(selectedId)) {
				graphics.fill(x0, y, rowRight, y + ROW_HEIGHT, ROW_SELECTED);
			} else if (hovered) {
				graphics.fill(x0, y, rowRight, y + ROW_HEIGHT, ROW_HOVER);
			}

			graphics.item(icon(r), x0 + 3, y + 4);
			int textX = x0 + 23;
			int textWidth = rowRight - textX - 3;

			String code = r.shortCode != null ? "#" + r.shortCode : "";
			int codeWidth = font.width(code);
			String rowName = (r.pinned ? "§6★ §r" : "") + displayName(r);
			graphics.text(font, font.plainSubstrByWidth(rowName, textWidth - codeWidth - 6), textX, y + 3, categoryColor(r.category), true);
			graphics.text(font, code, rowRight - 3 - codeWidth, y + 3, DIM, false);

			Sighting last = r.lastSighting();
			String sub = (r.note != null ? "§e✎ " + r.note + "§7 · " : "")
					+ (r.owner != null ? r.owner + " · " : "")
					+ (r.acquired != null ? r.acquired + " · " : "")
					+ (last != null ? last.describe() + " · " : "")
					+ Format.ago(r.lastSeen, now);
			graphics.text(font, font.plainSubstrByWidth(sub, textWidth), textX, y + 13, MUTED, false);
		}
		graphics.disableScissor();

		if (scrollbar) {
			int trackHeight = y1 - y0;
			int contentHeight = results.size() * ROW_HEIGHT;
			int thumbHeight = Math.max(16, trackHeight * trackHeight / contentHeight);
			int thumbY = y0 + (int) ((trackHeight - thumbHeight) * (listScroll / maxListScroll()));
			graphics.fill(x1 - 4, y0, x1, y1, 0x40FFFFFF);
			graphics.fill(x1 - 4, thumbY, x1, thumbY + thumbHeight, 0xFFAAAAAA);
		}
	}

	private void drawDetails(GuiGraphicsExtractor graphics) {
		int x0 = detailLeft() + 6;
		int x1 = detailRight() - 6;
		int y0 = panelTop() + 6;
		int y1 = panelBottom() - 4;

		ItemRecord r = selectedId == null ? null : db.get(selectedId);
		if (r == null) {
			graphics.centeredText(font, I18n.get("gui.uniqueitemtracker.select_item"), (x0 + x1) / 2, (y0 + y1) / 2 - 4, DIM);
			return;
		}

		// Header: icon + name, then category / code.
		graphics.item(icon(r), x0, y0);
		// Leave room for the watch and favorite buttons in the top-right corner.
		graphics.text(font, font.plainSubstrByWidth(displayName(r), x1 - x0 - 20 - 42), x0 + 20, y0, categoryColor(r.category), true);
		graphics.text(font, r.category + (r.shortCode != null ? "  #" + r.shortCode : ""), x0 + 20, y0 + 10, MUTED, false);

		// The note box sits between the header and the body.
		int bodyTop = noteBox.getY() + noteBox.getHeight() + 5;
		List<FormattedCharSequence> lines = detailLines(r, x1 - x0);
		int lineHeight = font.lineHeight + 1;
		double maxScroll = Math.max(0, lines.size() * lineHeight - (y1 - bodyTop));
		detailScroll = clamp(detailScroll, maxScroll);

		graphics.enableScissor(x0, bodyTop, x1 + 4, y1);
		int y = bodyTop - (int) detailScroll;
		for (FormattedCharSequence line : lines) {
			if (y + lineHeight >= bodyTop && y <= y1) {
				graphics.text(font, line, x0, y, TEXT, false);
			}
			y += lineHeight;
		}
		graphics.disableScissor();

		if (maxScroll > 0) {
			String scrollText = detailScroll < maxScroll ? I18n.get("gui.uniqueitemtracker.scroll_down") : I18n.get("gui.uniqueitemtracker.scroll_up");
			graphics.text(font, scrollText, x1 - font.width(I18n.get("gui.uniqueitemtracker.scroll_down")), y1 - 8, DIM, false);
		}
	}

	private List<FormattedCharSequence> detailLines(ItemRecord r, int maxWidth) {
		List<String> raw = new ArrayList<>();
		raw.add(I18n.get("gui.uniqueitemtracker.detail_id", r.id));
		if (r.detail != null) {
			raw.add(I18n.get("gui.uniqueitemtracker.detail_mission", r.detail));
		}
		if (r.acquired != null) {
			raw.add(I18n.get("gui.uniqueitemtracker.detail_acquired", r.acquired));
		}
		if (r.owner != null) {
			raw.add(I18n.get("gui.uniqueitemtracker.detail_owner", r.owner));
		}
		List<String> owners = ItemDatabase.ownerChain(r);
		if (owners.size() > 1) {
			raw.add(I18n.get("gui.uniqueitemtracker.detail_owners", String.join(" §8→ §f", owners)));
		}
		if (r.ownerUuid != null) {
			raw.add(I18n.get("gui.uniqueitemtracker.detail_owner_uuid", r.ownerUuid));
		}
		raw.add(I18n.get("gui.uniqueitemtracker.detail_type", r.itemType));
		if (!r.enchantments.isEmpty()) {
			raw.add(I18n.get("gui.uniqueitemtracker.detail_enchants", String.join(", ", r.enchantments)));
		}
		raw.add(I18n.get("gui.uniqueitemtracker.detail_first_seen", Format.dateTime(r.firstSeen)));
		raw.add(I18n.get("gui.uniqueitemtracker.detail_last_seen", Format.dateTime(r.lastSeen), Format.ago(r.lastSeen, System.currentTimeMillis())));
		if (r.server != null) {
			raw.add(I18n.get("gui.uniqueitemtracker.detail_server", r.server));
		}

		if (r.changes != null && !r.changes.isEmpty()) {
			raw.add("");
			raw.add(I18n.get("gui.uniqueitemtracker.detail_changes_header", r.changes.size()));
			for (int i = r.changes.size() - 1; i >= 0; i--) {
				ItemDatabase.ItemChange c = r.changes.get(i);
				String color = ItemDatabase.ItemChange.OWNER.equals(c.kind) ? "§e" : "§a";
				raw.add("§8" + Format.dateTime(c.at) + " " + color + c.kind + ": §f" + c.describe());
			}
		}

		raw.add("");
		raw.add(I18n.get("gui.uniqueitemtracker.detail_history_header", r.sightings.size()));
		for (int i = r.sightings.size() - 1; i >= 0; i--) {
			Sighting s = r.sightings.get(i);
			raw.add("§8" + Format.dateTime(s.first) + " §f" + s.describe());
		}

		if (!r.lore.isEmpty()) {
			raw.add("");
			raw.add(I18n.get("gui.uniqueitemtracker.detail_lore_header"));
			for (String line : r.lore) {
				raw.add("§5" + (line.isEmpty() ? " " : line));
			}
		}

		List<FormattedCharSequence> out = new ArrayList<>();
		for (String line : raw) {
			if (line.isEmpty()) {
				out.add(FormattedCharSequence.EMPTY);
			} else {
				out.addAll(font.split(Component.literal(line), maxWidth));
			}
		}
		return out;
	}

	private ItemStack icon(ItemRecord r) {
		String key = r.itemType + (r.enchantments.isEmpty() ? "" : "+glint");
		return icons.computeIfAbsent(key, k -> {
			Identifier id = r.itemType == null ? null : Identifier.tryParse(r.itemType);
			ItemStack stack = new ItemStack(id == null ? Items.BARRIER : BuiltInRegistries.ITEM.getValue(id));
			if (!r.enchantments.isEmpty()) {
				stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
			}
			return stack;
		});
	}

	private static int categoryColor(String category) {
		return switch (category == null ? "" : category) {
			case "Tool" -> 0xFF55FFFF;
			case "Weapon" -> 0xFFFF7777;
			case "Armour" -> 0xFF77FF77;
			case ItemIdParser.MISSION_CRYSTAL -> 0xFFFF77FF;
			default -> 0xFFFFFF77;
		};
	}

	// ---- show/sort dropdowns ----

	private static List<String> filterLabels() {
		List<String> labels = new ArrayList<>();
		for (Filter f : Filter.values()) {
			labels.add(f.label());
		}
		return labels;
	}

	private static List<String> sortLabels() {
		List<String> labels = new ArrayList<>();
		for (Sort s : Sort.values()) {
			labels.add(s.label());
		}
		return labels;
	}

	private void setFilter(Filter f) {
		filter = f;
		filterButton.setMessage(Component.translatable("gui.uniqueitemtracker.show_label", filter.label()));
		listScroll = 0;
		refresh();
	}

	private void setSort(Sort s) {
		sort = s;
		sortButton.setMessage(Component.translatable("gui.uniqueitemtracker.sort_label", sort.label()));
		refresh();
	}

	/** Closes the player popup and the show/sort dropdowns; called before opening any one of them. */
	private void closeAllPopups() {
		playerPopupOpen = false;
		if (filterDropdown != null) {
			filterDropdown.open = false;
		}
		if (sortDropdown != null) {
			sortDropdown.open = false;
		}
	}

	/** A small button-anchored popup list, used by the Show and Sort buttons. */
	private final class SimpleDropdown {
		private final Button button;
		private final int width;
		private final List<String> labels;
		boolean open;

		SimpleDropdown(Button button, int width, List<String> labels) {
			this.button = button;
			this.width = width;
			this.labels = labels;
		}

		private int left() {
			return Math.min(button.getX(), TrackerScreen.this.width - PAD - width);
		}

		private int top() {
			return button.getY() + button.getHeight() + 2;
		}

		private int height() {
			return Math.min(labels.size() * POPUP_ROW, panelBottom() - top()) + 4;
		}

		private boolean contains(double mx, double my) {
			return mx >= left() && mx < left() + width && my >= top() && my < top() + height();
		}

		void toggle() {
			boolean wasOpen = open;
			closeAllPopups();
			open = !wasOpen;
		}

		/** True if handled: this dropdown is open and ate the click. */
		boolean handleClick(double mx, double my, IntConsumer onSelect) {
			if (!open) {
				return false;
			}
			if (contains(mx, my)) {
				int row = (int) ((my - top() - 2) / POPUP_ROW);
				if (row >= 0 && row < labels.size()) {
					onSelect.accept(row);
				}
				open = false;
				return true;
			}
			if (!button.isMouseOver(mx, my)) {
				open = false;
				return true;
			}
			return false;
		}

		void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, int selectedIndex) {
			if (!open) {
				return;
			}
			int x0 = left();
			int y0 = top();
			int x1 = x0 + width;
			int y1 = y0 + height();
			graphics.fill(x0, y0, x1, y1, 0xF0101010);
			graphics.outline(x0, y0, x1 - x0, y1 - y0, 0xFFAAAAAA);
			for (int i = 0; i < labels.size(); i++) {
				int y = y0 + 2 + i * POPUP_ROW;
				if (y + POPUP_ROW > y1) {
					break;
				}
				boolean selected = i == selectedIndex;
				boolean hovered = mouseX >= x0 && mouseX < x1 && mouseY >= y && mouseY < y + POPUP_ROW;
				if (selected) {
					graphics.fill(x0 + 1, y, x1 - 1, y + POPUP_ROW, ROW_SELECTED);
				} else if (hovered) {
					graphics.fill(x0 + 1, y, x1 - 1, y + POPUP_ROW, ROW_HOVER);
				}
				graphics.text(font, font.plainSubstrByWidth(labels.get(i), width - 8), x0 + 4, y + 2, TEXT, false);
			}
		}
	}

	// ---- player filter ----

	private Component playerLabel() {
		return Component.translatable("gui.uniqueitemtracker.player_label", playerFilter == null ? I18n.get("gui.uniqueitemtracker.player_any") : playerFilter);
	}

	private void togglePlayerPopup() {
		boolean wasOpen = playerPopupOpen;
		closeAllPopups();
		playerPopupOpen = !wasOpen;
		if (playerPopupOpen) {
			popupPlayers = db.playerCounts();
			popupScroll = 0;
		}
	}

	private void setPlayerFilter(String player) {
		playerFilter = player;
		playerPopupOpen = false;
		playerButton.setMessage(playerLabel());
		listScroll = 0;
		refresh();
	}

	private int popupLeft() {
		return Math.min(playerButton.getX(), width - PAD - POPUP_WIDTH);
	}

	private int popupTop() {
		return playerButton.getY() + playerButton.getHeight() + 2;
	}

	/** Row 0 is "Any player"; the rest are popupPlayers. */
	private int popupRows() {
		return popupPlayers.size() + 1;
	}

	private int popupHeight() {
		return Math.min(popupRows() * POPUP_ROW, panelBottom() - popupTop()) + 4;
	}

	private double maxPopupScroll() {
		return Math.max(0, popupRows() * POPUP_ROW - (popupHeight() - 4));
	}

	private boolean inPopup(double mx, double my) {
		return mx >= popupLeft() && mx < popupLeft() + POPUP_WIDTH && my >= popupTop() && my < popupTop() + popupHeight();
	}

	private void drawPlayerPopup(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		int x0 = popupLeft();
		int y0 = popupTop();
		int x1 = x0 + POPUP_WIDTH;
		int y1 = y0 + popupHeight();
		graphics.fill(x0, y0, x1, y1, 0xF0101010);
		graphics.outline(x0, y0, x1 - x0, y1 - y0, 0xFFAAAAAA);

		graphics.enableScissor(x0 + 1, y0 + 2, x1 - 1, y1 - 2);
		for (int i = 0; i < popupRows(); i++) {
			int y = y0 + 2 + i * POPUP_ROW - (int) popupScroll;
			if (y + POPUP_ROW < y0 || y > y1) {
				continue;
			}
			String name = i == 0 ? null : popupPlayers.get(i - 1).getKey();
			boolean selected = i == 0 ? playerFilter == null : name.equalsIgnoreCase(playerFilter == null ? "" : playerFilter);
			boolean hovered = mouseX >= x0 && mouseX < x1 && mouseY >= y && mouseY < y + POPUP_ROW && mouseY >= y0 && mouseY < y1;
			if (selected) {
				graphics.fill(x0 + 1, y, x1 - 1, y + POPUP_ROW, ROW_SELECTED);
			} else if (hovered) {
				graphics.fill(x0 + 1, y, x1 - 1, y + POPUP_ROW, ROW_HOVER);
			}
			if (i == 0) {
				graphics.text(font, I18n.get("gui.uniqueitemtracker.any_player"), x0 + 4, y + 2, TEXT, false);
			} else {
				String count = String.valueOf(popupPlayers.get(i - 1).getValue());
				graphics.text(font, font.plainSubstrByWidth(name, POPUP_WIDTH - 16 - font.width(count)), x0 + 4, y + 2, TEXT, false);
				graphics.text(font, count, x1 - 4 - font.width(count), y + 2, DIM, false);
			}
		}
		graphics.disableScissor();
		if (popupPlayers.isEmpty()) {
			graphics.text(font, I18n.get("gui.uniqueitemtracker.no_players"), x0 + 4, y1 + 2, DIM, true);
		}
	}

	// ---- input ----

	/** True if handled: a popup (player filter, show filter, or sort) is open and ate this click. */
	private boolean handlePopupClick(double mouseX, double mouseY) {
		if (filterDropdown.handleClick(mouseX, mouseY, i -> setFilter(Filter.values()[i]))) {
			return true;
		}
		if (sortDropdown.handleClick(mouseX, mouseY, i -> setSort(Sort.values()[i]))) {
			return true;
		}
		if (!playerPopupOpen) {
			return false;
		}
		if (inPopup(mouseX, mouseY)) {
			int row = (int) ((mouseY - popupTop() - 2 + popupScroll) / POPUP_ROW);
			if (row == 0) {
				setPlayerFilter(null);
			} else if (row > 0 && row <= popupPlayers.size()) {
				setPlayerFilter(popupPlayers.get(row - 1).getKey());
			}
			return true;
		}
		if (!playerButton.isMouseOver(mouseX, mouseY)) {
			// Clicking anywhere else just closes the list.
			playerPopupOpen = false;
			return true;
		}
		return false;
	}

	/** True if handled: the click landed on a row in the item list. */
	private boolean handleListClick(double mouseX, double mouseY) {
		if (mouseX >= listLeft() && mouseX < listRight() - 5 && mouseY >= panelTop() && mouseY < panelBottom()) {
			int index = (int) ((mouseY - panelTop() - 1 + listScroll) / ROW_HEIGHT);
			if (index >= 0 && index < results.size()) {
				select(results.get(index).id);
				return true;
			}
		}
		return false;
	}

	//? if >=1.21.11 {
	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (handlePopupClick(event.x(), event.y())) {
			return true;
		}
		if (super.mouseClicked(event, doubleClick)) {
			return true;
		}
		return handleListClick(event.x(), event.y());
	}
	//?} else {
	/*@Override
	public boolean mouseClicked(double mouseX, double mouseY, int button) {
		if (handlePopupClick(mouseX, mouseY)) {
			return true;
		}
		if (super.mouseClicked(mouseX, mouseY, button)) {
			return true;
		}
		return handleListClick(mouseX, mouseY);
	}*/
	//?}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (playerPopupOpen && inPopup(mouseX, mouseY)) {
			popupScroll = clamp(popupScroll - scrollY * POPUP_ROW * 2, maxPopupScroll());
			return true;
		}
		if (mouseY >= panelTop() && mouseY < panelBottom()) {
			if (mouseX < listRight()) {
				listScroll = clamp(listScroll - scrollY * ROW_HEIGHT * 2, maxListScroll());
				return true;
			}
			if (mouseX >= detailLeft()) {
				detailScroll = Math.max(0, detailScroll - scrollY * (font.lineHeight + 1) * 3);
				return true;
			}
		}
		return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
	}

	private void select(String id) {
		if (!id.equals(selectedId)) {
			selectedId = id;
			detailScroll = 0;
		}
		disarm();
		updateButtons();
	}

	/** First click arms the button and asks for confirmation; a second click within 3 seconds goes ahead. */
	private boolean confirm(Button button) {
		if (armedButton == button && ticks <= armedUntil) {
			disarm();
			return true;
		}
		disarm();
		armedButton = button;
		armedUntil = ticks + CONFIRM_TICKS;
		button.setMessage(Component.translatable("gui.uniqueitemtracker.delete_confirm"));
		return false;
	}

	private void disarm() {
		armedButton = null;
		if (deleteButton != null) {
			deleteButton.setMessage(Component.translatable("gui.uniqueitemtracker.delete"));
			updateButtons();
		}
	}

	private void deleteSelected() {
		if (selectedId == null) {
			return;
		}
		// Select the row below (or above, at the end) so repeated deletes walk down the list.
		int index = indexOf(selectedId);
		ItemRecord removed = db.remove(selectedId);
		db.saveAsync();
		selectedId = null;
		refresh();
		if (!results.isEmpty()) {
			selectedId = results.get(Math.min(Math.max(index, 0), results.size() - 1)).id;
			detailScroll = 0;
		}
		updateButtons();
		showStatus(I18n.get("gui.uniqueitemtracker.deleted_status", removed == null ? I18n.get("gui.uniqueitemtracker.item_fallback") : removed.label()));
	}

	private void deleteShown() {
		int count = db.removeAll(results.stream().map(r -> r.id).toList());
		db.saveAsync();
		selectedId = null;
		listScroll = 0;
		refresh();
		showStatus(I18n.get(count == 1 ? "gui.uniqueitemtracker.deleted_count_singular" : "gui.uniqueitemtracker.deleted_count_plural", count));
	}

	private int indexOf(String id) {
		for (int i = 0; i < results.size(); i++) {
			if (results.get(i).id.equals(id)) {
				return i;
			}
		}
		return -1;
	}

	/** Copies the server's lookup command, e.g. "/toolsearch #MSLAVNM6", ready to paste into chat. */
	private void copySelectedId() {
		ItemRecord r = selectedId == null ? null : db.get(selectedId);
		if (r != null) {
			String command = toolSearchCommand(r);
			minecraft.keyboardHandler.setClipboard(command);
			showStatus(I18n.get("gui.uniqueitemtracker.copied_status", command));
		}
	}

	private void toggleFavorite() {
		ItemRecord r = selectedId == null ? null : db.get(selectedId);
		if (r != null) {
			db.setPinned(r.id, !r.pinned);
			// With the Favorites filter on, an unpinned item should drop out now, not at the next periodic refresh.
			refresh();
		}
	}

	private void toggleWatch() {
		ItemRecord r = selectedId == null ? null : db.get(selectedId);
		if (r != null) {
			boolean watching = AlertRules.toggle(config.watchlist, AlertRules.itemEntry(r));
			config.save();
			updateButtons();
			showStatus(I18n.get(watching ? "gui.uniqueitemtracker.watch_started" : "gui.uniqueitemtracker.watch_stopped", r.label()));
		}
	}

	private static Component watchLabel(boolean watching) {
		return Component.translatable(watching ? "gui.uniqueitemtracker.watch_on" : "gui.uniqueitemtracker.watch_off");
	}

	private static Component favoriteLabel(boolean pinned) {
		return Component.translatable(pinned ? "gui.uniqueitemtracker.favorite_on" : "gui.uniqueitemtracker.favorite_off");
	}

	private static String displayName(ItemRecord r) {
		String name = r.name == null ? "?" : r.name;
		return r.detail != null ? name + " - " + r.detail : name;
	}

	public static String toolSearchCommand(ItemRecord r) {
		// Items without a short code fall back to the UUID (or "#CODE" keys, which already carry the #).
		return "/toolsearch " + (r.shortCode != null ? "#" + r.shortCode : r.id);
	}

	private void showStatus(String text) {
		status = text;
		statusTicks = 100;
	}

	/** True if handled: a list-navigation or popup-closing key. */
	private boolean handleKeyPressed(int key) {
		boolean popupOpen = playerPopupOpen || filterDropdown.open || sortDropdown.open;
		if (popupOpen && key == InputConstants.KEY_ESCAPE) {
			closeAllPopups();
			return true;
		}
		if (!popupOpen && !results.isEmpty()) {
			if (key == InputConstants.KEY_UP) {
				moveSelection(-1);
				return true;
			}
			if (key == InputConstants.KEY_DOWN) {
				moveSelection(1);
				return true;
			}
			if (key == InputConstants.KEY_PAGEUP) {
				moveSelection(-visibleRows());
				return true;
			}
			if (key == InputConstants.KEY_PAGEDOWN) {
				moveSelection(visibleRows());
				return true;
			}
			// Home/End move the search cursor while it's focused, so only steal them otherwise.
			boolean editing = getFocused() instanceof EditBox;
			if (!editing && key == InputConstants.KEY_HOME) {
				selectIndex(0);
				return true;
			}
			if (!editing && key == InputConstants.KEY_END) {
				selectIndex(results.size() - 1);
				return true;
			}
		}
		return false;
	}

	//? if >=1.21.11 {
	@Override
	public boolean keyPressed(KeyEvent event) {
		if (handleKeyPressed(event.key())) {
			return true;
		}
		return super.keyPressed(event);
	}
	//?} else {
	/*@Override
	public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
		if (handleKeyPressed(keyCode)) {
			return true;
		}
		return super.keyPressed(keyCode, scanCode, modifiers);
	}*/
	//?}

	/** Rows fully visible in the list panel at once, for Page Up/Down. */
	private int visibleRows() {
		return Math.max(1, (panelBottom() - panelTop() - 2) / ROW_HEIGHT);
	}

	private void moveSelection(int delta) {
		int index = selectedId == null ? -1 : indexOf(selectedId);
		selectIndex((index < 0 ? 0 : index) + delta);
	}

	private void selectIndex(int index) {
		if (results.isEmpty()) {
			return;
		}
		index = Math.max(0, Math.min(index, results.size() - 1));
		select(results.get(index).id);
		scrollToVisible(index);
	}

	/** Adjusts listScroll just enough to bring the given row into view. */
	private void scrollToVisible(int index) {
		double rowTop = index * (double) ROW_HEIGHT;
		double rowBottom = rowTop + ROW_HEIGHT;
		double viewHeight = panelBottom() - panelTop() - 2;
		if (rowTop < listScroll) {
			listScroll = rowTop;
		} else if (rowBottom > listScroll + viewHeight) {
			listScroll = rowBottom - viewHeight;
		}
		listScroll = clamp(listScroll, maxListScroll());
	}

	@Override
	public void removed() {
		// Notes are saved as you type into memory; write them out when leaving the screen.
		if (db.hasUnsavedChanges()) {
			db.saveAsync();
		}
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
