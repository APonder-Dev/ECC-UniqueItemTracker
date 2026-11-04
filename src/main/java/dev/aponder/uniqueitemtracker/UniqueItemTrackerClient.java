package dev.aponder.uniqueitemtracker;

import com.mojang.blaze3d.platform.InputConstants;
import dev.aponder.uniqueitemtracker.command.TrackerCommands;
import dev.aponder.uniqueitemtracker.compat.ClientScreens;
import dev.aponder.uniqueitemtracker.data.Format;
import dev.aponder.uniqueitemtracker.data.ItemDatabase;
import dev.aponder.uniqueitemtracker.data.ItemDatabase.ItemRecord;
import dev.aponder.uniqueitemtracker.data.TrackerConfig;
import dev.aponder.uniqueitemtracker.gui.SettingsScreen;
import dev.aponder.uniqueitemtracker.gui.TrackerScreen;
import dev.aponder.uniqueitemtracker.parse.ItemIdParser;
import dev.aponder.uniqueitemtracker.scan.ItemScanner;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.loader.api.FabricLoader;
//? if >=26.1 {
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
//?} else
/*import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;*/
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Supplier;

/** Fabric client entrypoint: wires up the scanner, key bind, tooltip hook and the /uit command tree. */
public class UniqueItemTrackerClient implements ClientModInitializer, TrackerActions {
	public static final String MOD_ID = "uniqueitemtracker";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
	private static UniqueItemTrackerClient instance;

	/** Set once {@link #onInitializeClient()} has run; used by optional integrations such as ModMenu. */
	public static UniqueItemTrackerClient instance() {
		return instance;
	}

	private Path dataDir;
	private TrackerConfig config;
	private ItemDatabase db;
	private ItemScanner scanner;
	private KeyMapping openKey;
	/** Set by /uit gui and /uit settings; opened next tick, after the chat screen has closed. */
	private Supplier<Screen> pendingScreen;

	@Override
	public void onInitializeClient() {
		instance = this;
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

		TrackerCommands commands = new TrackerCommands(db, config, this);
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, buildContext) -> {
			dispatcher.register(commands.commandTree("uniqueitems"));
			dispatcher.register(commands.commandTree("uit"));
		});
	}

	private void openScreen(Minecraft client, String query) {
		ClientScreens.set(client, new TrackerScreen(db, config, this, query));
	}

	/** Used by /uit gui, /uit settings and the TrackerCommands class to open a screen next tick. */
	public void openPendingScreen(Supplier<Screen> screen) {
		this.pendingScreen = screen;
	}

	/** Used by this mod's own /uit settings command and by the optional ModMenu integration. */
	public Screen settingsScreen(Screen parent) {
		return new SettingsScreen(parent, config, this);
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
			return I18n.get("msg.uniqueitemtracker.import_read_failed", e.getMessage());
		}
		if (files.isEmpty()) {
			return I18n.get("msg.uniqueitemtracker.import_no_files");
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
		return I18n.get("msg.uniqueitemtracker.import_result", files.size() - failed, added, updated)
				+ (failed > 0 ? I18n.get("msg.uniqueitemtracker.import_result_failed_suffix", failed) : "");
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

	private void addTooltip(ItemStack stack, List<Component> lines) {
		ItemIdParser.ParsedId parsed = ItemScanner.parse(stack);
		if (parsed == null) {
			return;
		}
		ItemRecord record = db.get(parsed.id());
		if (record == null) {
			lines.add(Component.translatable("tooltip.uniqueitemtracker.not_logged"));
			return;
		}
		int holders = (int) record.sightings.stream().map(s -> s.holder).filter(h -> h != null).distinct().count();
		lines.add(Component.translatable("tooltip.uniqueitemtracker.stats", Format.dateTime(record.firstSeen), record.sightings.size(), holders));
	}
}
