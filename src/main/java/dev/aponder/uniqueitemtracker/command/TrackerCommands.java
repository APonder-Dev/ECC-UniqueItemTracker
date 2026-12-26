package dev.aponder.uniqueitemtracker.command;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import dev.aponder.uniqueitemtracker.UniqueItemTrackerClient;
import dev.aponder.uniqueitemtracker.compat.ChatEvents;
import dev.aponder.uniqueitemtracker.data.Format;
import dev.aponder.uniqueitemtracker.data.ItemDatabase;
import dev.aponder.uniqueitemtracker.data.ItemDatabase.ItemRecord;
import dev.aponder.uniqueitemtracker.data.ItemDatabase.Sighting;
import dev.aponder.uniqueitemtracker.data.TrackerConfig;
import dev.aponder.uniqueitemtracker.gui.TrackerScreen;
import dev.aponder.uniqueitemtracker.parse.ItemIdParser;
import dev.aponder.uniqueitemtracker.scan.AlertRules;
import dev.aponder.uniqueitemtracker.scan.ItemScanner;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** The /uit (and /uniqueitems) command tree: every subcommand's registration and handler. */
public final class TrackerCommands {
	private static final int PAGE_SIZE = 10;

	private final ItemDatabase db;
	private final TrackerConfig config;
	private final UniqueItemTrackerClient client;

	public TrackerCommands(ItemDatabase db, TrackerConfig config, UniqueItemTrackerClient client) {
		this.db = db;
		this.config = config;
		this.client = client;
	}

	// Brigadier's own literal/argument need a type witness here, or S infers as Object.
	private static LiteralArgumentBuilder<FabricClientCommandSource> literal(String name) {
		return LiteralArgumentBuilder.literal(name);
	}

	private static <T> RequiredArgumentBuilder<FabricClientCommandSource, T> argument(String name, ArgumentType<T> type) {
		return RequiredArgumentBuilder.argument(name, type);
	}

	public LiteralArgumentBuilder<FabricClientCommandSource> commandTree(String name) {
		return literal(name)
				.executes(this::showSummary)
				.then(literal("gui")
						.executes(ctx -> openGui(""))
						.then(argument("text", StringArgumentType.greedyString())
								.executes(ctx -> openGui(StringArgumentType.getString(ctx, "text")))))
				.then(literal("list")
						.executes(ctx -> showList(ctx, 1))
						.then(argument("page", IntegerArgumentType.integer(1))
								.executes(ctx -> showList(ctx, IntegerArgumentType.getInteger(ctx, "page")))))
				.then(literal("search")
						.then(argument("text", StringArgumentType.greedyString()).executes(this::search)))
				.then(literal("info")
						.then(argument("id", StringArgumentType.greedyString()).executes(this::info)))
				.then(literal("delete")
						.then(argument("id", StringArgumentType.greedyString()).executes(this::delete)))
				.then(literal("held").executes(this::held))
				.then(literal("debug").executes(this::debug))
				.then(literal("export").executes(this::export))
				.then(literal("share").executes(this::share))
				.then(literal("import").executes(ctx -> {
					ctx.getSource().sendFeedback(Component.translatable("msg.uniqueitemtracker.import_feedback", client.importShares()));
					return 1;
				}))
				.then(literal("settings").executes(ctx -> {
					client.openPendingScreen(() -> client.settingsScreen(null));
					return 1;
				}))
				.then(literal("watch")
						.executes(ctx -> watch(ctx, null))
						.then(argument("target", StringArgumentType.greedyString())
								.executes(ctx -> watch(ctx, StringArgumentType.getString(ctx, "target")))))
				.then(literal("note")
						.then(argument("idAndNote", StringArgumentType.greedyString()).executes(this::note)))
				.then(literal("tooltip").executes(ctx -> toggle(ctx, I18n.get("feature.uniqueitemtracker.tooltip"), () -> config.tooltipEnabled = !config.tooltipEnabled)))
				.then(literal("announce").executes(ctx -> toggle(ctx, I18n.get("feature.uniqueitemtracker.announce"), () -> config.announceNew = !config.announceNew)))
				.then(literal("nearby").executes(ctx -> toggle(ctx, I18n.get("feature.uniqueitemtracker.nearby"),
						() -> config.trackNearby = !config.trackNearby)))
				.then(literal("lostalerts").executes(ctx -> toggle(ctx, I18n.get("feature.uniqueitemtracker.lostalerts"),
						() -> config.strayAlerts = !config.strayAlerts)))
				.then(literal("containers").executes(ctx -> toggle(ctx, I18n.get("feature.uniqueitemtracker.containers"),
						() -> config.scanContainers = !config.scanContainers)));
	}

	private int openGui(String query) {
		client.openPendingScreen(() -> new TrackerScreen(db, config, client, query));
		return 1;
	}

	private int share(CommandContext<FabricClientCommandSource> ctx) {
		try {
			Path file = client.exportShare();
			ctx.getSource().sendFeedback(Component.translatable("msg.uniqueitemtracker.share_done", file));
		} catch (IOException e) {
			UniqueItemTrackerClient.LOGGER.warn("Share export failed", e);
			ctx.getSource().sendError(Component.translatable("msg.uniqueitemtracker.share_failed", e.getMessage()));
		}
		return 1;
	}

	/** /uit note #CODE some text (no text clears the note). */
	private int note(CommandContext<FabricClientCommandSource> ctx) {
		String input = StringArgumentType.getString(ctx, "idAndNote").strip();
		int space = input.indexOf(' ');
		String id = space < 0 ? input : input.substring(0, space);
		String text = space < 0 ? "" : input.substring(space + 1).strip();
		List<ItemRecord> hits = db.find(id);
		if (hits.size() != 1 || !matchesExactly(hits.getFirst(), id)) {
			ctx.getSource().sendError(Component.translatable("msg.uniqueitemtracker.note_need_exact"));
			return 0;
		}
		ItemRecord r = hits.getFirst();
		db.setNote(r.id, text);
		db.saveAsync();
		ctx.getSource().sendFeedback(text.isEmpty()
				? Component.translatable("msg.uniqueitemtracker.note_cleared", r.label())
				: Component.translatable("msg.uniqueitemtracker.note_set", r.label(), text));
		return 1;
	}

	private int showSummary(CommandContext<FabricClientCommandSource> ctx) {
		FabricClientCommandSource source = ctx.getSource();
		source.sendFeedback(Component.translatable("msg.uniqueitemtracker.summary_count", db.size()));
		StringBuilder counts = new StringBuilder("§7");
		for (Map.Entry<String, Integer> e : db.countByCategory().entrySet()) {
			counts.append(I18n.get(categoryLabelKey(e.getKey()))).append(": §f").append(e.getValue()).append("§7  ");
		}
		source.sendFeedback(Component.literal(counts.toString().strip()));
		List<ItemRecord> recent = db.all();
		for (int i = 0; i < Math.min(5, recent.size()); i++) {
			sendLine(source, recent.get(i));
		}
		source.sendFeedback(Component.translatable("msg.uniqueitemtracker.summary_help"));
		return 1;
	}

	private static String categoryLabelKey(String category) {
		return switch (category) {
			case "Tool" -> "gui.uniqueitemtracker.filter_tools";
			case "Weapon" -> "gui.uniqueitemtracker.filter_weapons";
			case "Armour" -> "gui.uniqueitemtracker.filter_armour";
			case ItemIdParser.MISSION_CRYSTAL -> "gui.uniqueitemtracker.filter_mission_crystals";
			default -> "gui.uniqueitemtracker.filter_items";
		};
	}

	private int showList(CommandContext<FabricClientCommandSource> ctx, int page) {
		List<ItemRecord> all = db.all();
		int pages = Math.max(1, (all.size() + PAGE_SIZE - 1) / PAGE_SIZE);
		page = Math.min(page, pages);
		ctx.getSource().sendFeedback(Component.translatable("msg.uniqueitemtracker.list_page", page, pages, all.size()));
		for (int i = (page - 1) * PAGE_SIZE; i < Math.min(all.size(), page * PAGE_SIZE); i++) {
			sendLine(ctx.getSource(), all.get(i));
		}
		return 1;
	}

	private int search(CommandContext<FabricClientCommandSource> ctx) {
		String text = StringArgumentType.getString(ctx, "text");
		List<ItemRecord> hits = db.search(text);
		ctx.getSource().sendFeedback(Component.translatable("msg.uniqueitemtracker.search_results", hits.size(), text));
		for (int i = 0; i < Math.min(hits.size(), 20); i++) {
			sendLine(ctx.getSource(), hits.get(i));
		}
		if (hits.size() > 20) {
			ctx.getSource().sendFeedback(Component.translatable("msg.uniqueitemtracker.search_more", hits.size() - 20));
		}
		return 1;
	}

	private int info(CommandContext<FabricClientCommandSource> ctx) {
		List<ItemRecord> hits = db.find(StringArgumentType.getString(ctx, "id"));
		if (hits.isEmpty()) {
			ctx.getSource().sendError(Component.translatable("msg.uniqueitemtracker.info_none"));
		} else if (hits.size() == 1) {
			sendDetails(ctx.getSource(), hits.getFirst());
		} else {
			ctx.getSource().sendFeedback(Component.translatable("msg.uniqueitemtracker.info_multiple", hits.size()));
			hits.stream().limit(10).forEach(r -> sendLine(ctx.getSource(), r));
		}
		return 1;
	}

	private int delete(CommandContext<FabricClientCommandSource> ctx) {
		List<ItemRecord> hits = db.find(StringArgumentType.getString(ctx, "id"));
		if (hits.size() != 1 || !matchesExactly(hits.getFirst(), StringArgumentType.getString(ctx, "id"))) {
			ctx.getSource().sendError(Component.translatable("msg.uniqueitemtracker.delete_need_exact"));
			return 0;
		}
		ItemRecord removed = db.remove(hits.getFirst().id);
		db.saveAsync();
		ctx.getSource().sendFeedback(Component.translatable("msg.uniqueitemtracker.delete_done", removed.label()));
		return 1;
	}

	private static boolean matchesExactly(ItemRecord r, String query) {
		String q = query.strip().replaceFirst("^#", "");
		return r.id.replaceFirst("^#", "").equalsIgnoreCase(q) || (r.shortCode != null && r.shortCode.equalsIgnoreCase(q));
	}

	private int held(CommandContext<FabricClientCommandSource> ctx) {
		ItemStack stack = Minecraft.getInstance().player.getMainHandItem();
		ItemIdParser.ParsedId parsed = ItemScanner.parse(stack);
		if (parsed == null) {
			ctx.getSource().sendError(Component.translatable("msg.uniqueitemtracker.held_none"));
			return 0;
		}
		ItemRecord record = db.get(parsed.id());
		if (record == null) {
			ctx.getSource().sendFeedback(Component.translatable("msg.uniqueitemtracker.held_not_logged", parsed.id()));
		} else {
			sendDetails(ctx.getSource(), record);
		}
		return 1;
	}

	/** Dumps the held item's raw lore and custom data, to check what the parser sees. */
	private int debug(CommandContext<FabricClientCommandSource> ctx) {
		FabricClientCommandSource source = ctx.getSource();
		ItemStack stack = Minecraft.getInstance().player.getMainHandItem();
		if (stack.isEmpty()) {
			source.sendError(Component.translatable("msg.uniqueitemtracker.debug_need_item"));
			return 0;
		}
		ItemIdParser.ParsedId parsed = ItemScanner.parse(stack);
		source.sendFeedback(Component.translatable("msg.uniqueitemtracker.debug_header", stack.getHoverName().getString()));
		source.sendFeedback(Component.translatable("msg.uniqueitemtracker.debug_parsed", parsed == null ? I18n.get("msg.uniqueitemtracker.debug_parsed_none")
				: I18n.get("msg.uniqueitemtracker.debug_parsed_found", parsed.id(), parsed.shortCode(), parsed.owner(), parsed.ownerUuid(), parsed.source())));
		List<String> lore = ItemScanner.loreLines(stack);
		for (int i = 0; i < lore.size(); i++) {
			source.sendFeedback(Component.translatable("msg.uniqueitemtracker.debug_lore_line", i, lore.get(i)));
		}
		String custom = ItemScanner.customData(stack);
		source.sendFeedback(Component.translatable("msg.uniqueitemtracker.debug_custom_data", custom == null ? I18n.get("msg.uniqueitemtracker.debug_custom_data_none") : custom));
		UniqueItemTrackerClient.LOGGER.info("Debug {}: parsed={} lore={} customData={}", stack.getHoverName().getString(), parsed, lore, custom);
		return 1;
	}

	private int export(CommandContext<FabricClientCommandSource> ctx) {
		try {
			Path file = client.exportCsv();
			ctx.getSource().sendFeedback(Component.translatable("msg.uniqueitemtracker.export_done", db.size(), file));
		} catch (IOException e) {
			UniqueItemTrackerClient.LOGGER.warn("Export failed", e);
			ctx.getSource().sendError(Component.translatable("msg.uniqueitemtracker.export_failed", e.getMessage()));
		}
		return 1;
	}

	private int toggle(CommandContext<FabricClientCommandSource> ctx, String what, java.util.function.BooleanSupplier flip) {
		boolean on = flip.getAsBoolean();
		config.save();
		ctx.getSource().sendFeedback(Component.translatable(on ? "msg.uniqueitemtracker.toggle_on" : "msg.uniqueitemtracker.toggle_off", what));
		return 1;
	}

	/** "#LWZOZGBW Mythic Pick (Tool) - Wazupbutrcup - Inventory (Wazupbutrcup), 5m ago"; click it for /uit info. */
	private static void sendLine(FabricClientCommandSource source, ItemRecord r) {
		Sighting last = r.lastSighting();
		String text = "§b" + r.label() + " §8(" + r.category + ")"
				+ (r.owner != null ? I18n.get("msg.uniqueitemtracker.line_owner_suffix", r.owner) : "")
				+ (last != null ? I18n.get("msg.uniqueitemtracker.line_sighting_suffix", last.describe()) : "")
				+ " §8" + Format.ago(r.lastSeen, System.currentTimeMillis());
		source.sendFeedback(Component.literal(text).withStyle(style -> ChatEvents.runCommand(style,
				"/uit info " + r.id, Component.translatable("msg.uniqueitemtracker.click_for_details"))));
	}

	/** /uit watch (list), or /uit watch <item code / ID / player> to start or stop watching it. */
	private int watch(CommandContext<FabricClientCommandSource> ctx, String target) {
		FabricClientCommandSource source = ctx.getSource();
		if (target == null) {
			if (config.watchlist.isEmpty()) {
				source.sendFeedback(Component.translatable("msg.uniqueitemtracker.watch_empty"));
			} else {
				source.sendFeedback(Component.translatable("msg.uniqueitemtracker.watch_list", config.watchlist.size()));
				for (String entry : config.watchlist) {
					source.sendFeedback(Component.literal("§7 - §f" + entry).withStyle(style -> ChatEvents.runCommand(style,
							"/uit watch " + entry, Component.translatable("msg.uniqueitemtracker.click_to_unwatch"))));
				}
			}
			return 1;
		}
		boolean now = AlertRules.toggle(config.watchlist, target);
		config.save();
		source.sendFeedback(Component.translatable(now ? "msg.uniqueitemtracker.watch_added" : "msg.uniqueitemtracker.watch_removed",
				AlertRules.normalize(target)));
		return 1;
	}

	private void sendDetails(FabricClientCommandSource source, ItemRecord r) {
		Consumer<String> line = text -> source.sendFeedback(Component.literal(text));
		line.accept(I18n.get("msg.uniqueitemtracker.detail_header", r.label()));
		line.accept(I18n.get("msg.uniqueitemtracker.detail_id", r.id));
		line.accept(I18n.get("msg.uniqueitemtracker.detail_type", r.itemType, r.category));
		if (r.detail != null) {
			line.accept(I18n.get("msg.uniqueitemtracker.detail_mission", r.detail));
		}
		if (r.acquired != null) {
			line.accept(I18n.get("msg.uniqueitemtracker.detail_acquired", r.acquired));
		}
		if (r.owner != null) {
			line.accept(r.ownerUuid != null
					? I18n.get("msg.uniqueitemtracker.detail_owner_with_uuid", r.owner, r.ownerUuid)
					: I18n.get("msg.uniqueitemtracker.detail_owner", r.owner));
		}
		List<String> owners = ItemDatabase.ownerChain(r);
		if (owners.size() > 1) {
			line.accept(I18n.get("msg.uniqueitemtracker.detail_owners", String.join(" §8→ §f", owners)));
		}
		if (r.note != null) {
			line.accept(I18n.get("msg.uniqueitemtracker.detail_note", r.note));
		}
		if (!r.enchantments.isEmpty()) {
			line.accept(I18n.get("msg.uniqueitemtracker.detail_enchants", String.join(", ", r.enchantments)));
		}
		if (r.changes != null && !r.changes.isEmpty()) {
			line.accept(I18n.get("msg.uniqueitemtracker.detail_changes_header", r.changes.size()));
			for (ItemDatabase.ItemChange c : r.changes.subList(Math.max(0, r.changes.size() - 10), r.changes.size())) {
				line.accept(I18n.get("msg.uniqueitemtracker.detail_change_line", Format.dateTime(c.at), c.kind, c.describe()));
			}
		}
		line.accept(I18n.get("msg.uniqueitemtracker.detail_seen_summary", Format.dateTime(r.firstSeen), Format.dateTime(r.lastSeen)));
		line.accept(I18n.get("msg.uniqueitemtracker.detail_history_header", r.sightings.size()));
		int from = Math.max(0, r.sightings.size() - 15);
		if (from > 0) {
			line.accept(I18n.get("msg.uniqueitemtracker.detail_history_first", r.sightings.getFirst().describe(), Format.dateTime(r.sightings.getFirst().first)));
		}
		for (Sighting s : r.sightings.subList(from, r.sightings.size())) {
			line.accept(I18n.get("msg.uniqueitemtracker.detail_history_line", Format.dateTime(s.first), s.describe()));
		}
		String toolSearch = TrackerScreen.toolSearchCommand(r);
		String entry = AlertRules.itemEntry(r);
		boolean watching = AlertRules.isWatching(config.watchlist, entry);
		source.sendFeedback(Component.translatable("msg.uniqueitemtracker.detail_toolsearch").withStyle(style -> ChatEvents.suggestCommand(style,
						toolSearch, Component.translatable("msg.uniqueitemtracker.click_to_paste", toolSearch)))
				.append(Component.literal("  "))
				.append(Component.translatable(watching ? "msg.uniqueitemtracker.detail_unwatch" : "msg.uniqueitemtracker.detail_watch")
						.withStyle(style -> ChatEvents.runCommand(style, "/uit watch " + entry,
								Component.translatable(watching ? "msg.uniqueitemtracker.click_to_unwatch" : "msg.uniqueitemtracker.click_to_watch")))));
	}
}
