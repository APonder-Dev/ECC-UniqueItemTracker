package dev.aponder.uniqueitemtracker;

import dev.aponder.uniqueitemtracker.ItemDatabase.ItemRecord;
import dev.aponder.uniqueitemtracker.ItemDatabase.Sighting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import com.mojang.blaze3d.platform.InputConstants;
//? if >=1.21.11 {
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
//?}
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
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
	private static final int POPUP_WIDTH = 170;
	private static final String DELETE_LABEL = "Delete";
	private static final String DELETE_SHOWN_LABEL = "Delete shown";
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
		ALL("All", null), TOOLS("Tools", "Tool"), WEAPONS("Weapons", "Weapon"), ARMOUR("Armour", "Armour"),
		MISSION_CRYSTALS("Mission Crystals", ItemIdParser.MISSION_CRYSTAL), ITEMS("Items", "Item");

		final String label;
		final String category;

		Filter(String label, String category) {
			this.label = label;
			this.category = category;
		}
	}

	private enum Sort {
		LAST_SEEN("Last seen"), FIRST_SEEN("First seen"), NAME("Name"), SIGHTINGS("Sightings");

		final String label;

		Sort(String label) {
			this.label = label;
		}
	}

	private final ItemDatabase db;
	private final TrackerConfig config;
	private final TrackerActions actions;
	private final String initialQuery;
	private final Map<String, ItemStack> icons = new HashMap<>();

	private EditBox search;
	/** Your note on the selected item, shown at the top of the details panel. */
	private EditBox noteBox;
	/** Item whose note the box is showing; typing saves to this one. */
	private String noteBoxId;
	private Button filterButton;
	private Button sortButton;
	private Button playerButton;
	/** Only show items owned by or last seen with this player; null for everyone. */
	private String playerFilter;
	private boolean playerPopupOpen;
	private List<Map.Entry<String, Integer>> popupPlayers = List.of();
	private double popupScroll;
	private Button copyButton;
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
		super(Component.literal("Unique Item Tracker"));
		this.db = db;
		this.config = config;
		this.actions = actions;
		this.initialQuery = initialQuery == null ? "" : initialQuery;
	}

	@Override
	protected void init() {
		String query = search != null ? search.getValue() : initialQuery;
		int searchWidth = width - PAD * 2 - (PLAYER_WIDTH + 4) - (FILTER_WIDTH + 4) - (BUTTON_WIDTH + 4);
		search = new EditBox(font, PAD, 22, searchWidth, 20, Component.literal("Search"));
		search.setHint(Component.literal("Search name, #code, owner, enchant, holder..."));
		search.setMaxLength(100);
		search.setValue(query);
		search.setResponder(text -> {
			listScroll = 0;
			refresh();
		});
		addRenderableWidget(search);

		playerButton = addRenderableWidget(Button.builder(playerLabel(), b -> togglePlayerPopup())
				.bounds(PAD + searchWidth + 4, 22, PLAYER_WIDTH, 20).build());
		playerPopupOpen = false;

		filterButton = addRenderableWidget(Button.builder(Component.literal("Show: " + filter.label), b -> {
			filter = Filter.values()[(filter.ordinal() + 1) % Filter.values().length];
			b.setMessage(Component.literal("Show: " + filter.label));
			listScroll = 0;
			refresh();
		}).bounds(PAD + searchWidth + 4 + PLAYER_WIDTH + 4, 22, FILTER_WIDTH, 20).build());

		sortButton = addRenderableWidget(Button.builder(Component.literal("Sort: " + sort.label), b -> {
			sort = Sort.values()[(sort.ordinal() + 1) % Sort.values().length];
			b.setMessage(Component.literal("Sort: " + sort.label));
			refresh();
		}).bounds(PAD + searchWidth + 4 + PLAYER_WIDTH + 4 + FILTER_WIDTH + 4, 22, BUTTON_WIDTH, 20).build());

		int buttonY = height - BOTTOM + 6;
		copyButton = addRenderableWidget(Button.builder(Component.literal("Copy /toolsearch"), b -> copySelectedId())
				.bounds(PAD, buttonY, 100, 20).build());
		deleteButton = addRenderableWidget(Button.builder(Component.literal(DELETE_LABEL), b -> {
			if (confirm(b)) {
				deleteSelected();
			}
		}).bounds(PAD + 104, buttonY, 70, 20).build());
		deleteShownButton = addRenderableWidget(Button.builder(Component.literal(DELETE_SHOWN_LABEL), b -> {
			if (confirm(b)) {
				deleteShown();
			}
		}).bounds(PAD + 178, buttonY, 100, 20).build());
		armedButton = null;
		addRenderableWidget(Button.builder(Component.literal("Settings"), b ->
						ClientScreens.set(minecraft, new SettingsScreen(this, config, actions)))
				.bounds(width - PAD - 80 - 4 - 70, buttonY, 70, 20).build());
		addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose())
				.bounds(width - PAD - 80, buttonY, 80, 20).build());

		noteBox = new EditBox(font, detailLeft() + 6, panelTop() + 30, detailRight() - detailLeft() - 12, 16, Component.literal("Note"));
		noteBox.setHint(Component.literal("Add a note or tags (searchable)..."));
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
		deleteButton.active = selectedId != null;
		deleteShownButton.active = !results.isEmpty();
		if (armedButton == null) {
			deleteShownButton.setMessage(Component.literal(results.size() == db.size()
					? "Delete all"
					: DELETE_SHOWN_LABEL + " (" + results.size() + ")"));
		}
	}

	// ---- layout ----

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

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		super.extractRenderState(graphics, mouseX, mouseY, partialTick);

		graphics.text(font, "Unique Item Tracker", PAD, 8, TITLE, true);
		String count = results.size() == db.size()
				? db.size() + " IDs logged"
				: results.size() + " of " + db.size() + " IDs";
		graphics.text(font, count, width - PAD - font.width(count), 8, MUTED, true);

		drawPanel(graphics, listLeft(), panelTop(), listRight(), panelBottom());
		drawPanel(graphics, detailLeft(), panelTop(), detailRight(), panelBottom());
		drawList(graphics, mouseX, mouseY);
		drawDetails(graphics);
		if (playerPopupOpen) {
			// Above the list's item icons. No stratum system pre-1.21.11; draw order already does it.
			//? if >=1.21.11
			graphics.nextStratum();
			drawPlayerPopup(graphics, mouseX, mouseY);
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
			String msg = db.size() == 0 ? "Nothing logged yet" : "No IDs match";
			String hint = db.size() == 0 ? "IDed items you see are logged automatically" : "Try a different search or filter";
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
			graphics.text(font, font.plainSubstrByWidth(displayName(r), textWidth - codeWidth - 6), textX, y + 3, categoryColor(r.category), true);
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
			graphics.centeredText(font, "Select an item", (x0 + x1) / 2, (y0 + y1) / 2 - 4, DIM);
			return;
		}

		// Header: icon + name, then category / code.
		graphics.item(icon(r), x0, y0);
		graphics.text(font, font.plainSubstrByWidth(displayName(r), x1 - x0 - 20), x0 + 20, y0, categoryColor(r.category), true);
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
			graphics.text(font, detailScroll < maxScroll ? "▼ scroll" : "▲", x1 - font.width("▼ scroll"), y1 - 8, DIM, false);
		}
	}

	private List<FormattedCharSequence> detailLines(ItemRecord r, int maxWidth) {
		List<String> raw = new ArrayList<>();
		raw.add("§7ID: §f" + r.id);
		if (r.detail != null) {
			raw.add("§7Mission: §b" + r.detail);
		}
		if (r.acquired != null) {
			raw.add("§7Acquired: §f" + r.acquired);
		}
		if (r.owner != null) {
			raw.add("§7Owner: §f" + r.owner);
		}
		List<String> owners = ItemDatabase.ownerChain(r);
		if (owners.size() > 1) {
			raw.add("§7Owners: §f" + String.join(" §8→ §f", owners));
		}
		if (r.ownerUuid != null) {
			raw.add("§7Owner UUID: §8" + r.ownerUuid);
		}
		raw.add("§7Type: §f" + r.itemType);
		if (!r.enchantments.isEmpty()) {
			raw.add("§7Enchants: §b" + String.join(", ", r.enchantments));
		}
		raw.add("§7First seen: §f" + Format.dateTime(r.firstSeen));
		raw.add("§7Last seen: §f" + Format.dateTime(r.lastSeen) + " §8(" + Format.ago(r.lastSeen, System.currentTimeMillis()) + ")");
		if (r.server != null) {
			raw.add("§7Server: §f" + r.server);
		}

		if (r.changes != null && !r.changes.isEmpty()) {
			raw.add("");
			raw.add("§6Changes §8(" + r.changes.size() + ", newest first)");
			for (int i = r.changes.size() - 1; i >= 0; i--) {
				ItemDatabase.ItemChange c = r.changes.get(i);
				String color = ItemDatabase.ItemChange.OWNER.equals(c.kind) ? "§e" : "§a";
				raw.add("§8" + Format.dateTime(c.at) + " " + color + c.kind + ": §f" + c.describe());
			}
		}

		raw.add("");
		raw.add("§6History §8(" + r.sightings.size() + ", newest first)");
		for (int i = r.sightings.size() - 1; i >= 0; i--) {
			Sighting s = r.sightings.get(i);
			raw.add("§8" + Format.dateTime(s.first) + " §f" + s.describe());
		}

		if (!r.lore.isEmpty()) {
			raw.add("");
			raw.add("§6Lore");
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

	// ---- player filter ----

	private Component playerLabel() {
		return Component.literal("Player: " + (playerFilter == null ? "Any" : playerFilter));
	}

	private void togglePlayerPopup() {
		playerPopupOpen = !playerPopupOpen;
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
				graphics.text(font, "Any player", x0 + 4, y + 2, TEXT, false);
			} else {
				String count = String.valueOf(popupPlayers.get(i - 1).getValue());
				graphics.text(font, font.plainSubstrByWidth(name, POPUP_WIDTH - 16 - font.width(count)), x0 + 4, y + 2, TEXT, false);
				graphics.text(font, count, x1 - 4 - font.width(count), y + 2, DIM, false);
			}
		}
		graphics.disableScissor();
		if (popupPlayers.isEmpty()) {
			graphics.text(font, "No players logged yet", x0 + 4, y1 + 2, DIM, true);
		}
	}

	// ---- input ----

	/** True if handled: the player-filter popup is open and ate this click. */
	private boolean handlePopupClick(double mouseX, double mouseY) {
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
		button.setMessage(Component.literal("§cConfirm?"));
		return false;
	}

	private void disarm() {
		armedButton = null;
		if (deleteButton != null) {
			deleteButton.setMessage(Component.literal(DELETE_LABEL));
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
		db.save();
		selectedId = null;
		refresh();
		if (!results.isEmpty()) {
			selectedId = results.get(Math.min(Math.max(index, 0), results.size() - 1)).id;
			detailScroll = 0;
		}
		updateButtons();
		showStatus("Deleted " + (removed == null ? "item" : removed.label()));
	}

	private void deleteShown() {
		int count = db.removeAll(results.stream().map(r -> r.id).toList());
		db.save();
		selectedId = null;
		listScroll = 0;
		refresh();
		showStatus("Deleted " + count + (count == 1 ? " item" : " items"));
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
			showStatus("Copied " + command);
		}
	}

	private static String displayName(ItemRecord r) {
		String name = r.name == null ? "?" : r.name;
		return r.detail != null ? name + " - " + r.detail : name;
	}

	static String toolSearchCommand(ItemRecord r) {
		// Items without a short code fall back to the UUID (or "#CODE" keys, which already carry the #).
		return "/toolsearch " + (r.shortCode != null ? "#" + r.shortCode : r.id);
	}

	private void showStatus(String text) {
		status = text;
		statusTicks = 100;
	}

	/** True if handled: a list-navigation or popup-closing key. */
	private boolean handleKeyPressed(int key) {
		if (playerPopupOpen && key == InputConstants.KEY_ESCAPE) {
			playerPopupOpen = false;
			return true;
		}
		if (!playerPopupOpen && !results.isEmpty()) {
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
			db.save();
		}
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
