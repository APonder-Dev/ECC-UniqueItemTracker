package dev.aponder.uniqueitemtracker.scan;

import dev.aponder.uniqueitemtracker.UniqueItemTrackerClient;
import dev.aponder.uniqueitemtracker.compat.ClientChat;
import dev.aponder.uniqueitemtracker.compat.ClientScreens;
import dev.aponder.uniqueitemtracker.data.ItemDatabase;
import dev.aponder.uniqueitemtracker.data.ItemDatabase.ItemInfo;
import dev.aponder.uniqueitemtracker.data.ItemDatabase.ItemRecord;
import dev.aponder.uniqueitemtracker.data.ItemDatabase.Sighting;
import dev.aponder.uniqueitemtracker.data.TrackerConfig;
import dev.aponder.uniqueitemtracker.parse.ItemIdParser;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.client.Minecraft;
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
	private final List<ItemRecord> newThisTick = new ArrayList<>();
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
			db.save();
		}
		announceNew(client);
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
			switch (entity) {
				case ItemEntity item -> record(client, item.getItem(), () -> new Sighting(
						"ground:" + dim + ":" + pos.toShortString(), "On ground", null, dim, pos.getX(), pos.getY(), pos.getZ()));
				case ItemFrame frame -> record(client, frame.getItem(), () -> new Sighting(
						"frame:" + dim + ":" + pos.toShortString(), "Item frame", null, dim, pos.getX(), pos.getY(), pos.getZ()));
				case LivingEntity living -> {
					String holder = living.getName().getString();
					// Players are identified by name; mobs and armour stands by where they stand.
					String key = living instanceof Player
							? "equip:" + holder
							: "equip:" + BuiltInRegistries.ENTITY_TYPE.getKey(living.getType()) + ":" + dim + ":" + pos.toShortString();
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
		switch (db.observeDetailed(parsed, info(stack), seen, server(client), now)) {
			case NEW_ITEM -> newThisTick.add(db.get(parsed.id()));
			case NEW_PLACE -> {
				ItemRecord r = db.get(parsed.id());
				String where = StrayAlerts.check(r, seen, client.player.getName().getString(), now);
				if (where != null && config.strayAlerts) {
					strayAlert(client, r, where);
				}
			}
			case SAME_PLACE -> {
			}
		}
	}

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

	private static void strayAlert(Minecraft client, ItemRecord r, String where) {
		ClientChat.send(client.player, Component.literal("§c[Unique Items] §fYour §b" + r.label() + " §fwas seen: §e" + where));
		client.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_BELL, 1.0f));
		UniqueItemTrackerClient.LOGGER.info("Stray item {} seen: {}", r.id, where);
	}

	private void announceNew(Minecraft client) {
		if (newThisTick.isEmpty()) {
			return;
		}
		if (config.announceNew && client.player != null) {
			if (newThisTick.size() <= 3) {
				for (ItemRecord r : newThisTick) {
					Sighting s = r.lastSighting();
					ClientChat.send(client.player, Component.literal("§6[Unique Items] §fNew " + r.category.toLowerCase()
							+ ": §b" + r.label() + " §7- " + (s == null ? "" : s.describe())));
				}
			} else {
				ClientChat.send(client.player, Component.literal("§6[Unique Items] §fLogged §b" + newThisTick.size()
						+ "§f new IDs §7(/uit list)"));
			}
		}
		newThisTick.clear();
	}

	private static String dimension(Minecraft client) {
		return client.level.dimension().identifier().toString();
	}

	static String server(Minecraft client) {
		return client.getCurrentServer() != null ? client.getCurrentServer().ip : "singleplayer";
	}
}
