package dev.aponder.uniqueitemtracker;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import dev.aponder.uniqueitemtracker.ItemDatabase.ItemRecord;
import dev.aponder.uniqueitemtracker.ItemDatabase.Sighting;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.loader.api.FabricLoader;
import com.mojang.blaze3d.platform.InputConstants;
//? if >=26.1 {
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
//?} else
/*import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;*/
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;


public class UniqueItemTrackerClient implements ClientModInitializer, TrackerActions {
	public static final String MOD_ID = "uniqueitemtracker";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
	private static final String PREFIX = "§6[Unique Items] ";
	private static final int PAGE_SIZE = 10;

	private Path dataDir;
	private TrackerConfig config;
	private ItemDatabase db;
	private ItemScanner scanner;
	private KeyMapping openKey;
	/** Set by /uit gui and /uit settings; opened next tick, after the chat screen has closed. */
	private java.util.function.Supplier<net.minecraft.client.gui.screens.Screen> pendingScreen;

	@Override
	public void onInitializeClient() {
		dataDir = FabricLoader.getInstance().getConfigDir().resolve(MOD_ID);
		migrateOldDataDir(FabricLoader.getInstance().getConfigDir().resolve("toolidtracker"));
		config = TrackerConfig.load(dataDir.resolve("config.json"));
		db = ItemDatabase.load(dataDir.resolve("items.json"));
		scanner = new ItemScanner(db, config);
		LOGGER.info("Loaded {} tracked item IDs", db.size());

		KeyMapping openKeyMapping;
		//? if >=1.21.11 {
		openKeyMapping = new KeyMapping("key.uniqueitemtracker.open", InputConstants.KEY_U,
				KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "main")));
		//?} else
		/*openKeyMapping = new KeyMapping("key.uniqueitemtracker.open", InputConstants.KEY_U, KeyMapping.CATEGORY_MISC);*/
		//? if >=26.1 {
		openKey = KeyMappingHelper.registerKeyMapping(openKeyMapping);
		//?} else
		/*openKey = KeyBindingHelper.registerKeyBinding(openKeyMapping);*/

		ClientTickEvents.END_CLIENT_TICK.register(scanner::tick);
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (openKey.consumeClick()) {
				if (ClientScreens.get(client) == null) {
					openScreen(client, "");
				}
			}
			if (pendingScreen != null) {
				ClientScreens.set(client, pendingScreen.get());
				pendingScreen = null;
			}
		});
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> db.save());
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> db.save());

		UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
			if (level.isClientSide()) {
				scanner.onBlockUsed(hit.getBlockPos());
			}
			return InteractionResult.PASS;
		});
		ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
			if (screen instanceof AbstractContainerScreen<?>) {
				scanner.onContainerOpened(screen);
			}
		});

		ItemTooltipCallback.EVENT.register((stack, context, flag, lines) -> {
			if (config.tooltipEnabled) {
				addTooltip(stack, lines);
			}
		});

		ClientCommandRegistrationCallback.EVENT.register((dispatcher, buildContext) -> {
			dispatcher.register(commandTree("uniqueitems"));
			dispatcher.register(commandTree("uit"));
		});
	}

	private void openScreen(Minecraft client, String query) {
		ClientScreens.set(client, new TrackerScreen(db, config, this, query));
	}

	// ---- TrackerActions ----

	@Override
	public Path exportCsv() throws IOException {
		db.save();
		return db.exportCsv(dataDir.resolve("export-" + Format.fileStamp(System.currentTimeMillis()) + ".csv"));
	}

	@Override
	public Path exportShare() throws IOException {
		db.save();
		String me = Minecraft.getInstance().player != null ? Minecraft.getInstance().player.getName().getString() : "unknown";
		long now = System.currentTimeMillis();
		return db.exportShare(dataDir.resolve("shared").resolve("share-" + me + "-" + Format.fileStamp(now) + ".json"), me, now);
	}

	@Override
	public String importShares() {
		Path importDir = dataDir.resolve("import");
		Path doneDir = importDir.resolve("imported");
		List<Path> files;
		try {
			java.nio.file.Files.createDirectories(doneDir);
			try (var stream = java.nio.file.Files.list(importDir)) {
				files = stream.filter(p -> p.getFileName().toString().endsWith(".json")).sorted().toList();
			}
		} catch (IOException e) {
			LOGGER.warn("Could not read {}", importDir, e);
			return "Could not read the import folder: " + e.getMessage();
		}
		if (files.isEmpty()) {
			return "No share files in the 'import' folder (use Open folder)";
		}
		int added = 0;
		int updated = 0;
		int failed = 0;
		for (Path file : files) {
			try {
				ItemDatabase.ShareFile share = ItemDatabase.readShare(file);
				ItemDatabase.MergeResult result = db.merge(share.items, share.exportedBy == null ? "a friend" : share.exportedBy);
				added += result.added();
				updated += result.updated();
				// Move it aside so it isn't imported twice.
				java.nio.file.Files.move(file, doneDir.resolve(file.getFileName()), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
			} catch (IOException e) {
				LOGGER.warn("Failed to import {}", file, e);
				failed++;
			}
		}
		db.save();
		return "Imported " + (files.size() - failed) + " file(s): " + added + " new items, " + updated + " updated"
				+ (failed > 0 ? " (" + failed + " failed, see log)" : "");
	}

	@Override
	public Path dataDir() {
		return dataDir;
	}

	@Override
	public void openFolder(Path folder) {
		try {
			java.nio.file.Files.createDirectories(folder.resolve("import"));
			String os = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT);
			String[] command = os.contains("win") ? new String[] {"explorer", folder.toAbsolutePath().toString()}
					: os.contains("mac") ? new String[] {"open", folder.toAbsolutePath().toString()}
					: new String[] {"xdg-open", folder.toAbsolutePath().toString()};
			new ProcessBuilder(command).start();
		} catch (IOException e) {
			LOGGER.warn("Could not open {}", folder, e);
		}
	}

	/** The mod used to be called Tool ID Tracker; carry its data over once. */
	private void migrateOldDataDir(Path oldDir) {
		if (java.nio.file.Files.isDirectory(oldDir) && !java.nio.file.Files.exists(dataDir)) {
			try {
				java.nio.file.Files.move(oldDir, dataDir);
				LOGGER.info("Moved data from {} to {}", oldDir, dataDir);
			} catch (IOException e) {
				LOGGER.warn("Failed to move old data from {}", oldDir, e);
			}
		}
	}

	// Brigadier's own literal/argument need a type witness here, or S infers as Object.
	private static LiteralArgumentBuilder<FabricClientCommandSource> literal(String name) {
		return LiteralArgumentBuilder.literal(name);
	}

	private static <T> RequiredArgumentBuilder<FabricClientCommandSource, T> argument(String name, ArgumentType<T> type) {
		return RequiredArgumentBuilder.argument(name, type);
	}

	private LiteralArgumentBuilder<FabricClientCommandSource> commandTree(String name) {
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
					ctx.getSource().sendFeedback(Component.literal(PREFIX + "§f" + importShares()));
					return 1;
				}))
				.then(literal("settings").executes(ctx -> {
					pendingScreen = () -> new SettingsScreen(null, config, this);
					return 1;
				}))
				.then(literal("note")
						.then(argument("idAndNote", StringArgumentType.greedyString()).executes(this::note)))
				.then(literal("tooltip").executes(ctx -> toggle(ctx, "Tooltip line", () -> config.tooltipEnabled = !config.tooltipEnabled)))
				.then(literal("announce").executes(ctx -> toggle(ctx, "New-ID chat alerts", () -> config.announceNew = !config.announceNew)))
				.then(literal("nearby").executes(ctx -> toggle(ctx, "Tracking nearby players/mobs/dropped items/item frames",
						() -> config.trackNearby = !config.trackNearby)))
				.then(literal("lostalerts").executes(ctx -> toggle(ctx, "Alerts when your items turn up elsewhere",
						() -> config.strayAlerts = !config.strayAlerts)))
				.then(literal("containers").executes(ctx -> toggle(ctx, "Scanning opened containers",
						() -> config.scanContainers = !config.scanContainers)));
	}

	private int openGui(String query) {
		pendingScreen = () -> new TrackerScreen(db, config, this, query);
		return 1;
	}

	private int share(CommandContext<FabricClientCommandSource> ctx) {
		try {
			Path file = exportShare();
			ctx.getSource().sendFeedback(Component.literal(PREFIX + "§fSaved share file §e" + file
					+ "§f. Send it to a friend; they put it in their §econfig/uniqueitemtracker/import§f folder and run §e/uit import§f."));
		} catch (IOException e) {
			LOGGER.warn("Share export failed", e);
			ctx.getSource().sendError(Component.literal("Share export failed: " + e.getMessage()));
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
			ctx.getSource().sendError(Component.literal("Give an exact #code first, e.g. /uit note #MD16A8IL lent to Steve"));
			return 0;
		}
		ItemRecord r = hits.getFirst();
		db.setNote(r.id, text);
		db.save();
		ctx.getSource().sendFeedback(Component.literal(PREFIX + "§f" + (text.isEmpty() ? "Cleared note on §b" + r.label()
				: "Note on §b" + r.label() + "§f: §e" + text)));
		return 1;
	}

	private void addTooltip(ItemStack stack, List<Component> lines) {
		ItemIdParser.ParsedId parsed = ItemScanner.parse(stack);
		if (parsed == null) {
			return;
		}
		ItemRecord record = db.get(parsed.id());
		if (record == null) {
			lines.add(Component.literal("§8Unique Items: not logged yet"));
			return;
		}
		int holders = (int) record.sightings.stream().map(s -> s.holder).filter(h -> h != null).distinct().count();
		lines.add(Component.literal("§8Unique Items: first seen " + Format.dateTime(record.firstSeen)
				+ " · " + record.sightings.size() + " sightings · " + holders + " holders"));
	}

	private int showSummary(CommandContext<FabricClientCommandSource> ctx) {
		FabricClientCommandSource source = ctx.getSource();
		source.sendFeedback(Component.literal(PREFIX + "§f" + db.size() + " unique IDs logged"));
		StringBuilder counts = new StringBuilder("§7");
		for (Map.Entry<String, Integer> e : db.countByCategory().entrySet()) {
			counts.append(e.getKey().equals("Armour") ? "Armour" : e.getKey() + "s").append(": §f").append(e.getValue()).append("§7  ");
		}
		source.sendFeedback(Component.literal(counts.toString().strip()));
		List<ItemRecord> recent = db.all();
		for (int i = 0; i < Math.min(5, recent.size()); i++) {
			sendLine(source, recent.get(i));
		}
		source.sendFeedback(Component.literal("§8/uit gui (or press U) | settings | list | search <text> | info <id> | note <id> <text> | held | share | import | debug"));
		return 1;
	}

	private int showList(CommandContext<FabricClientCommandSource> ctx, int page) {
		List<ItemRecord> all = db.all();
		int pages = Math.max(1, (all.size() + PAGE_SIZE - 1) / PAGE_SIZE);
		page = Math.min(page, pages);
		ctx.getSource().sendFeedback(Component.literal(PREFIX + "§fPage " + page + "/" + pages + " §7(" + all.size() + " IDs, newest first)"));
		for (int i = (page - 1) * PAGE_SIZE; i < Math.min(all.size(), page * PAGE_SIZE); i++) {
			sendLine(ctx.getSource(), all.get(i));
		}
		return 1;
	}

	private int search(CommandContext<FabricClientCommandSource> ctx) {
		String text = StringArgumentType.getString(ctx, "text");
		List<ItemRecord> hits = db.search(text);
		ctx.getSource().sendFeedback(Component.literal(PREFIX + "§f" + hits.size() + " matches for §e" + text));
		for (int i = 0; i < Math.min(hits.size(), 20); i++) {
			sendLine(ctx.getSource(), hits.get(i));
		}
		if (hits.size() > 20) {
			ctx.getSource().sendFeedback(Component.literal("§7...and " + (hits.size() - 20) + " more (narrow your search or /uit export)"));
		}
		return 1;
	}

	private int info(CommandContext<FabricClientCommandSource> ctx) {
		List<ItemRecord> hits = db.find(StringArgumentType.getString(ctx, "id"));
		if (hits.isEmpty()) {
			ctx.getSource().sendError(Component.literal("No tracked item matches that."));
		} else if (hits.size() == 1) {
			sendDetails(ctx.getSource(), hits.getFirst());
		} else {
			ctx.getSource().sendFeedback(Component.literal(PREFIX + "§f" + hits.size() + " matches, be more specific:"));
			hits.stream().limit(10).forEach(r -> sendLine(ctx.getSource(), r));
		}
		return 1;
	}

	private int delete(CommandContext<FabricClientCommandSource> ctx) {
		List<ItemRecord> hits = db.find(StringArgumentType.getString(ctx, "id"));
		if (hits.size() != 1 || !matchesExactly(hits.getFirst(), StringArgumentType.getString(ctx, "id"))) {
			ctx.getSource().sendError(Component.literal("Give an exact #code or ID to delete (use the search screen to delete several)."));
			return 0;
		}
		ItemRecord removed = db.remove(hits.getFirst().id);
		db.save();
		ctx.getSource().sendFeedback(Component.literal(PREFIX + "§fDeleted §b" + removed.label()));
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
			ctx.getSource().sendError(Component.literal("The held item has no unique ID. Try /uit debug to see its raw data."));
			return 0;
		}
		ItemRecord record = db.get(parsed.id());
		if (record == null) {
			ctx.getSource().sendFeedback(Component.literal(PREFIX + "§fID §b" + parsed.id() + "§f not logged yet (it will be within a second)."));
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
			source.sendError(Component.literal("Hold an item first."));
			return 0;
		}
		ItemIdParser.ParsedId parsed = ItemScanner.parse(stack);
		source.sendFeedback(Component.literal(PREFIX + "§fDebug: " + stack.getHoverName().getString()));
		source.sendFeedback(Component.literal("§7Parsed: §f" + (parsed == null ? "no ID found"
				: "id=" + parsed.id() + " code=" + parsed.shortCode() + " owner=" + parsed.owner() + " ownerUuid=" + parsed.ownerUuid() + " (from " + parsed.source() + ")")));
		List<String> lore = ItemScanner.loreLines(stack);
		for (int i = 0; i < lore.size(); i++) {
			source.sendFeedback(Component.literal("§8" + i + ": §7" + lore.get(i)));
		}
		String custom = ItemScanner.customData(stack);
		source.sendFeedback(Component.literal("§7Custom data: §f" + (custom == null ? "none" : custom)));
		LOGGER.info("Debug {}: parsed={} lore={} customData={}", stack.getHoverName().getString(), parsed, lore, custom);
		return 1;
	}

	private int export(CommandContext<FabricClientCommandSource> ctx) {
		try {
			Path file = exportCsv();
			ctx.getSource().sendFeedback(Component.literal(PREFIX + "§fExported " + db.size() + " IDs to §e" + file));
		} catch (IOException e) {
			LOGGER.warn("Export failed", e);
			ctx.getSource().sendError(Component.literal("Export failed: " + e.getMessage()));
		}
		return 1;
	}

	private int toggle(CommandContext<FabricClientCommandSource> ctx, String what, java.util.function.BooleanSupplier flip) {
		boolean on = flip.getAsBoolean();
		config.save();
		ctx.getSource().sendFeedback(Component.literal(PREFIX + "§f" + what + " " + (on ? "§aon" : "§coff")));
		return 1;
	}

	/** "#LWZOZGBW Mythic Pick (Tool) - Wazupbutrcup - Inventory (Wazupbutrcup), 5m ago" */
	private static void sendLine(FabricClientCommandSource source, ItemRecord r) {
		Sighting last = r.lastSighting();
		source.sendFeedback(Component.literal("§b" + r.label() + " §8(" + r.category + ")"
				+ (r.owner != null ? " §7owner §f" + r.owner : "")
				+ (last != null ? " §7- " + last.describe() : "")
				+ " §8" + Format.ago(r.lastSeen, System.currentTimeMillis())));
	}

	private static void sendDetails(FabricClientCommandSource source, ItemRecord r) {
		Consumer<String> line = text -> source.sendFeedback(Component.literal(text));
		line.accept(PREFIX + "§b" + r.label());
		line.accept("§7ID: §f" + r.id);
		line.accept("§7Type: §f" + r.itemType + " §8(" + r.category + ")");
		if (r.detail != null) {
			line.accept("§7Mission: §b" + r.detail);
		}
		if (r.acquired != null) {
			line.accept("§7Acquired: §f" + r.acquired);
		}
		if (r.owner != null) {
			line.accept("§7Owner: §f" + r.owner + (r.ownerUuid != null ? " §8(" + r.ownerUuid + ")" : ""));
		}
		List<String> owners = ItemDatabase.ownerChain(r);
		if (owners.size() > 1) {
			line.accept("§7Owners: §f" + String.join(" §8→ §f", owners));
		}
		if (r.note != null) {
			line.accept("§7Note: §e" + r.note);
		}
		if (!r.enchantments.isEmpty()) {
			line.accept("§7Enchants: §f" + String.join(", ", r.enchantments));
		}
		if (r.changes != null && !r.changes.isEmpty()) {
			line.accept("§7Changes (" + r.changes.size() + "):");
			for (ItemDatabase.ItemChange c : r.changes.subList(Math.max(0, r.changes.size() - 10), r.changes.size())) {
				line.accept("§8  " + Format.dateTime(c.at) + " §a" + c.kind + ": §f" + c.describe());
			}
		}
		line.accept("§7First seen: §f" + Format.dateTime(r.firstSeen) + " §7Last seen: §f" + Format.dateTime(r.lastSeen));
		line.accept("§7History (" + r.sightings.size() + "):");
		int from = Math.max(0, r.sightings.size() - 15);
		if (from > 0) {
			line.accept("§8  ...first: " + r.sightings.getFirst().describe() + " " + Format.dateTime(r.sightings.getFirst().first));
		}
		for (Sighting s : r.sightings.subList(from, r.sightings.size())) {
			line.accept("§8  " + Format.dateTime(s.first) + " §f" + s.describe());
		}
	}
}
