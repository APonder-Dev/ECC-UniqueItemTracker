package dev.aponder.uniqueitemtracker.scan;

import dev.aponder.uniqueitemtracker.UniqueItemTrackerClient;
import dev.aponder.uniqueitemtracker.compat.ClientChat;
import dev.aponder.uniqueitemtracker.compat.ClientScreens;
import dev.aponder.uniqueitemtracker.compat.ClientToasts;
import dev.aponder.uniqueitemtracker.data.ItemDatabase;
import dev.aponder.uniqueitemtracker.data.ItemDatabase.ItemInfo;
import dev.aponder.uniqueitemtracker.data.ItemDatabase.ItemRecord;
import dev.aponder.uniqueitemtracker.data.ItemDatabase.Sighting;
import dev.aponder.uniqueitemtracker.data.TrackerConfig;
import dev.aponder.uniqueitemtracker.parse.ItemIdParser;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Periodically looks at your inventory, opened containers and (if enabled) nearby entities, and records the uniquely-IDed items. */
public class ItemScanner {
	private static final int INVENTORY_INTERVAL = 20;
	private static final int CONTAINER_INTERVAL = 10;
	private static final int ENTITY_INTERVAL = 40;
	private static final int SAVE_INTERVAL = 200;
	/** Last-seen times alone are only written this often (and on disconnect / quit). */
	private static final int TIMESTAMP_SAVE_INTERVAL = 20 * 60 * 5;
	/** A container screen opening this soon after right-clicking a block belongs to that block. */
	private static final long BLOCK_USE_WINDOW_MS = 2_000;

	private final ItemDatabase db;
	private final TrackerConfig config;
	private static final SystemToast.SystemToastId TOAST_ID = new SystemToast.SystemToastId(6000L);

	private final List<ItemRecord> newThisTick = new ArrayList<>();
	private final List<Spotted> watchedThisTick = new ArrayList<>();
	private int ticks;

	private BlockPos lastUsedBlock;
	private long lastUsedBlockAt;
	private BlockPos containerPos;
	private Object openContainerScreen;

	public ItemScanner(ItemDatabase db, TrackerConfig config) {
		this.db = db;
		this.config = config;
	}

	public void onBlockUsed(BlockPos pos) {
		lastUsedBlock = pos.immutable();
		lastUsedBlockAt = System.currentTimeMillis();
	}

	/** Called when a container screen opens: remember which block (if any) it belongs to. */
	public void onContainerOpened(Object screen) {
		if (screen == openContainerScreen) {
			// Same screen re-initialised (window resize): keep the position we already have.
			return;
		}
		openContainerScreen = screen;
		containerPos = lastUsedBlock != null && System.currentTimeMillis() - lastUsedBlockAt <= BLOCK_USE_WINDOW_MS
				? lastUsedBlock
				: null;
		lastUsedBlock = null;
	}

	public void tick(Minecraft client) {
		if (client.player == null || client.level == null) {
			return;
		}
		ticks++;
		if (ticks % INVENTORY_INTERVAL == 0) {
			scanInventory(client);
		}
		if (config.scanContainers && ticks % CONTAINER_INTERVAL == 0) {
			scanContainer(client);
		}
		if (config.trackNearby && ticks % ENTITY_INTERVAL == 0) {
			scanEntities(client);
		}
		if ((ticks % SAVE_INTERVAL == 0 && db.isDirty())
				|| (ticks % TIMESTAMP_SAVE_INTERVAL == 0 && db.hasUnsavedChanges())) {
			db.saveAsync();
		}
		announceNew(client);
		announceWatched(client);
	}

	private void scanInventory(Minecraft client) {
		var player = client.player;
		String name = player.getName().getString();
		Inventory inventory = player.getInventory();
		for (int i = 0; i < inventory.getContainerSize(); i++) {
			record(client, inventory.getItem(i), () -> new Sighting("inv:" + name, "Inventory", name, null, null, null, null));
		}
	}

	private void scanContainer(Minecraft client) {
		if (!(ClientScreens.get(client) instanceof AbstractContainerScreen<?> screen)
				|| screen instanceof InventoryScreen || screen instanceof CreativeModeInventoryScreen) {
			return;
		}
		String title = screen.getTitle().getString();
		String dim = dimension(client);
		BlockPos pos = containerPos;
		for (Slot slot : screen.getMenu().slots) {
			if (slot.container instanceof Inventory) {
				continue;
			}
			record(client, slot.getItem(), () -> pos == null
					? new Sighting("container:" + title, "Container: " + title, null, null, null, null, null)
					: new Sighting("container:" + dim + ":" + pos.toShortString() + ":" + title, "Container: " + title,
							null, dim, pos.getX(), pos.getY(), pos.getZ()));
		}
	}

	/** Opt-in (/uit nearby): other players' and mobs' gear, dropped items and item frames. */
	private void scanEntities(Minecraft client) {
		String dim = dimension(client);
		for (Entity entity : client.level.entitiesForRendering()) {
			if (entity == client.player) {
				continue;
			}
			BlockPos pos = entity.blockPosition();
			// Things that move (dropped items drifting, mobs walking) are keyed by entity, not position,
			// so moving doesn't log a new sighting (and a stray alert) every block.
			String entityId = entity.getUUID().toString();
			switch (entity) {
				case ItemEntity item -> record(client, item.getItem(), () -> new Sighting(
						"ground:" + dim + ":" + entityId, "On ground", null, dim, pos.getX(), pos.getY(), pos.getZ()));
				case ItemFrame frame -> record(client, frame.getItem(), () -> new Sighting(
						"frame:" + dim + ":" + pos.toShortString(), "Item frame", null, dim, pos.getX(), pos.getY(), pos.getZ()));
				case LivingEntity living -> {
					String holder = living.getName().getString();
					// Players are identified by name; mobs and armour stands by where they stand.
					String key = living instanceof Player
							? "equip:" + holder
							: "equip:" + BuiltInRegistries.ENTITY_TYPE.getKey(living.getType()) + ":" + entityId;
					String where = living instanceof Player ? "Equipped" : "Equipped by mob";
					for (EquipmentSlot slot : EquipmentSlot.values()) {
						record(client, living.getItemBySlot(slot), () -> new Sighting(
								key, where, holder, dim, pos.getX(), pos.getY(), pos.getZ()));
					}
				}
				default -> {
				}
			}
		}
	}

	private void record(Minecraft client, ItemStack stack, java.util.function.Supplier<Sighting> sighting) {
		if (stack.isEmpty()) {
			return;
		}
		ItemIdParser.ParsedId parsed = parse(stack);
		if (parsed == null) {
			return;
		}
		Sighting seen = sighting.get();
		long now = System.currentTimeMillis();
		String me = client.player.getName().getString();
		ItemRecord before = db.get(parsed.id());
		String previousOwner = before == null ? null : before.owner;
		ItemDatabase.Observation observation = db.observeDetailed(parsed, info(stack), seen, server(client), now);
		ItemRecord r = db.get(parsed.id());
		switch (observation) {
			case NEW_ITEM -> newThisTick.add(r);
			case NEW_PLACE -> {
				String where = StrayAlerts.check(r, seen, me, now);
				if (where != null && config.strayAlerts) {
					strayAlert(client, r, where);
				}
			}
			case SAME_PLACE -> {
			}
		}
		if (config.ownerAlerts && AlertRules.ownerChanged(previousOwner, r.owner)) {
			ownerAlert(client, r, previousOwner);
		}
		if (observation != ItemDatabase.Observation.SAME_PLACE && AlertRules.watched(config.watchlist, r, seen, me, now)) {
			watchedThisTick.add(new Spotted(r, seen.describe()));
		}
	}

	private record Spotted(ItemRecord record, String where) {}

	/** The item's unique ID, or null if it has none. */
	public static ItemIdParser.ParsedId parse(ItemStack stack) {
		ItemIdParser.ParsedId fromLore = ItemIdParser.parseLore(loreLines(stack));
		if (fromLore != null) {
			return fromLore;
		}
		String fromCustom = ItemIdParser.parseCustomData(customData(stack));
		return fromCustom == null ? null : new ItemIdParser.ParsedId(fromCustom, null, null, null, "custom_data");
	}

	public static List<String> loreLines(ItemStack stack) {
		ItemLore lore = stack.get(DataComponents.LORE);
		if (lore == null) {
			return List.of();
		}
		List<String> lines = new ArrayList<>();
		for (Component line : lore.lines()) {
			lines.add(ItemIdParser.clean(line.getString()));
		}
		return lines;
	}

	public static String customData(ItemStack stack) {
		CustomData data = stack.get(DataComponents.CUSTOM_DATA);
		return data == null || data.isEmpty() ? null : data.copyTag().toString();
	}

	static ItemInfo info(ItemStack stack) {
		List<String> enchantments = new ArrayList<>();
		ItemEnchantments enchants = stack.get(DataComponents.ENCHANTMENTS);
		if (enchants != null) {
			for (Object2IntMap.Entry<Holder<Enchantment>> entry : enchants.entrySet()) {
				enchantments.add(Enchantment.getFullname(entry.getKey(), entry.getIntValue()).getString());
			}
		}
		return new ItemInfo(
				stack.getHoverName().getString(),
				BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(),
				loreLines(stack),
				enchantments);
	}

	private void strayAlert(Minecraft client, ItemRecord r, String where) {
		alert(client, Component.translatable("msg.uniqueitemtracker.stray_alert", r.label(), where),
				Component.translatable("toast.uniqueitemtracker.stray_title"),
				Component.translatable("toast.uniqueitemtracker.item_where", r.label(), where));
		bell(client);
		UniqueItemTrackerClient.LOGGER.info("Stray item {} seen: {}", r.id, where);
	}

	private void ownerAlert(Minecraft client, ItemRecord r, String previousOwner) {
		alert(client, Component.translatable("msg.uniqueitemtracker.owner_alert", r.label(), previousOwner, r.owner),
				Component.translatable("toast.uniqueitemtracker.owner_title"),
				Component.translatable("toast.uniqueitemtracker.owner_body", r.label(), previousOwner, r.owner));
		UniqueItemTrackerClient.LOGGER.info("Owner of {} changed: {} -> {}", r.id, previousOwner, r.owner);
	}

	/** Shows an alert as a toast, a chat line or both, per the Alerts setting. */
	private void alert(Minecraft client, Component chat, Component toastTitle, Component toastBody) {
		TrackerConfig.AlertStyle style = config.alertStyle == null ? TrackerConfig.AlertStyle.TOAST : config.alertStyle;
		if (style != TrackerConfig.AlertStyle.TOAST && client.player != null) {
			ClientChat.send(client.player, chat);
		}
		if (style != TrackerConfig.AlertStyle.CHAT) {
			ClientToasts.show(client, TOAST_ID, toastTitle, toastBody);
		}
	}

	private static void bell(Minecraft client) {
		// 26.4 removed forUI(sound, pitch); its one-argument form uses the same default pitch of 1.
		//? if >=26.4 {
		/*client.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_BELL));*/
		//?} else
		client.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_BELL, 1.0f));
	}

	private void announceNew(Minecraft client) {
		if (newThisTick.isEmpty()) {
			return;
		}
		if (config.announceNew && client.player != null) {
			if (newThisTick.size() <= 3) {
				for (ItemRecord r : newThisTick) {
					Sighting s = r.lastSighting();
					String where = s == null ? "" : s.describe();
					String category = r.category == null ? "item" : r.category.toLowerCase(Locale.ROOT);
					alert(client, Component.translatable("msg.uniqueitemtracker.announce_new", category, r.label(), where),
							Component.translatable("toast.uniqueitemtracker.new_title", category),
							Component.translatable("toast.uniqueitemtracker.item_where", r.label(), where));
				}
			} else {
				alert(client, Component.translatable("msg.uniqueitemtracker.announce_many", newThisTick.size()),
						Component.translatable("toast.uniqueitemtracker.many_title", newThisTick.size()),
						Component.translatable("toast.uniqueitemtracker.many_body"));
			}
		}
		newThisTick.clear();
	}

	/** Watched items seen somewhere new this tick; batched so a watched player walking past is one alert, not six. */
	private void announceWatched(Minecraft client) {
		if (watchedThisTick.isEmpty()) {
			return;
		}
		if (client.player != null) {
			if (watchedThisTick.size() <= 2) {
				for (Spotted s : watchedThisTick) {
					alert(client, Component.translatable("msg.uniqueitemtracker.watch_alert", s.record().label(), s.where()),
							Component.translatable("toast.uniqueitemtracker.watch_title"),
							Component.translatable("toast.uniqueitemtracker.item_where", s.record().label(), s.where()));
				}
			} else {
				alert(client, Component.translatable("msg.uniqueitemtracker.watch_alert_many", watchedThisTick.size()),
						Component.translatable("toast.uniqueitemtracker.watch_title"),
						Component.translatable("toast.uniqueitemtracker.watch_many_body", watchedThisTick.size()));
			}
			bell(client);
		}
		watchedThisTick.clear();
	}

	private static String dimension(Minecraft client) {
		return client.level.dimension().identifier().toString();
	}

	static String server(Minecraft client) {
		return client.getCurrentServer() != null ? client.getCurrentServer().ip : "singleplayer";
	}
}
