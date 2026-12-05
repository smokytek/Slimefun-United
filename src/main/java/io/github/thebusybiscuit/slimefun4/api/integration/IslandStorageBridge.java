package io.github.thebusybiscuit.slimefun4.api.integration;

import com.xzavier0722.mc.plugin.slimefun4.storage.controller.ASlimefunDataContainer;
import com.xzavier0722.mc.plugin.slimefun4.storage.controller.BlockDataController;
import com.xzavier0722.mc.plugin.slimefun4.storage.controller.SlimefunBlockData;
import com.xzavier0722.mc.plugin.slimefun4.storage.controller.SlimefunUniversalBlockData;
import com.xzavier0722.mc.plugin.slimefun4.storage.controller.attributes.UniversalBlock;
import com.xzavier0722.mc.plugin.slimefun4.storage.controller.attributes.UniversalDataTrait;
import com.xzavier0722.mc.plugin.slimefun4.storage.util.StorageCacheUtils;
import io.github.thebusybiscuit.slimefun4.api.items.ItemState;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import io.github.thebusybiscuit.slimefun4.implementation.items.blocks.HologramProjector;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import me.mrCookieSlime.Slimefun.api.inventory.DirtyChestMenu;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Skull;
import org.bukkit.inventory.ItemStack;
import org.bukkit.profile.PlayerProfile;

/**
 * Coordinates island backups with Slimefun's own storage and placement services.
 * The caller keeps each chunk loaded until its future completes and prevents gameplay edits in the affected area.
 * Coordinates passed to the chunk methods are inclusive. Snapshot maps can be stored in Bukkit YAML.
 * Start operations on the server thread and never wait there for a returned future.
 */
public final class IslandStorageBridge {

    private static final int SCHEMA = 1;

    private IslandStorageBridge() {}

    public static CompletableFuture<List<Map<String, Object>>> snapshotChunk(
            Chunk chunk, int minX, int maxX, int minZ, int maxZ) {
        return controller().readIslandChunk(chunk, minX, maxX, minZ, maxZ).thenCompose(records -> onMain(() -> {
            List<Map<String, Object>> result = new ArrayList<>();
            for (var entry : records.entrySet()) {
                var location = entry.getKey();
                var record = entry.getValue();
                if (!record.isPendingRemove() && !location.getBlock().getType().isAir()) {
                    result.add(snapshotBlock(location, record));
                }
            }
            return result;
        }));
    }

    public static CompletableFuture<Void> clearChunk(Chunk chunk, int minX, int maxX, int minZ, int maxZ) {
        return controller().readIslandChunk(chunk, minX, maxX, minZ, maxZ).thenCompose(records -> onMain(() -> {
            var writes = new ArrayList<CompletableFuture<Void>>();
            for (var entry : records.entrySet()) {
                var location = entry.getKey();
                var record = entry.getValue();
                writes.add(clearBlock(location, record));
            }
            // The caller can supply bounds spanning the entire island. Clip them to the
            // current chunk so that the holograms being removed match its deletion stage.
            int x = chunk.getX() << 4;
            int z = chunk.getZ() << 4;
            Slimefun.getHologramsService().clearIslandHolograms(chunk.getWorld(),
                    Math.max(x, minX), Math.min(x + 15, maxX), Math.max(z, minZ), Math.min(z + 15, maxZ));
            return CompletableFuture.allOf(writes.toArray(CompletableFuture[]::new));
        }).thenCompose(result -> result));
    }

    public static CompletableFuture<Void> clearWorld(World world) {
        var writes = new ArrayList<CompletableFuture<Void>>();
        for (var chunk : controller().getAllLoadedChunkData(world)) {
            for (var record : chunk.getAllBlockData()) {
                writes.add(clearBlock(record.getLocation(), record));
            }
        }
        for (var record : controller().getIslandUniversalBlocks(world)) {
            writes.add(clearBlock(record.getLastPresent().toLocation(), record));
        }
        Slimefun.getHologramsService().clearIslandHolograms(world,
                Integer.MIN_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MAX_VALUE);
        return CompletableFuture.allOf(writes.toArray(CompletableFuture[]::new))
                .thenCompose(ignored -> controller().clearIslandWorldRecords(world));
    }

    private static CompletableFuture<Void> clearBlock(Location location, ASlimefunDataContainer record) {
        var write = controller().clearIslandBlock(location, record);
        if (location.getWorld().isChunkLoaded(location.getBlockX() >> 4, location.getBlockZ() >> 4)) {
            var block = location.getBlock();
            Slimefun.getBlockDataService().clearBlockData(block);
            plugin().getBlockListener().clearIslandModel(block, SlimefunItem.getById(record.getSfId()));
        }
        if (record instanceof SlimefunUniversalBlockData universal) {
            Slimefun.getAndroidVisuals().remove(universal.getUUID());
        }
        Slimefun.getNetworkManager().updateAllNetworks(location);
        return write;
    }

    public static void validateBlock(Map<String, Object> snapshot) {
        if (!(snapshot.get("schema") instanceof Number number) || number.intValue() != SCHEMA) {
            throw new IllegalArgumentException("Invalid Slimefun island backup schema");
        }
        SlimefunItem item = SlimefunItem.getById((String) snapshot.get("id"));
        if (item == null || item.getState() != ItemState.ENABLED) {
            throw new IllegalStateException("Slimefun item unavailable: " + snapshot.get("id"));
        }
        if (!(snapshot.get("data") instanceof Map<?, ?>) || !(snapshot.get("inventory") instanceof List<?>)
                || !(snapshot.get("model") instanceof Map<?, ?> model)) {
            throw new IllegalArgumentException("Incomplete Slimefun data for " + item.getId());
        }
        plugin().getBlockListener().validateIslandModel(model);
        if (item instanceof HologramProjector && !Bukkit.getPluginManager().isPluginEnabled("SottoSopraHolograms")) {
            throw new IllegalStateException("SottoSopraHolograms is required to restore the hologram projector");
        }
    }

    public static CompletableFuture<Void> restoreBlock(World world, int x, int y, int z, Map<String, Object> snapshot) {
        try {
            validateBlock(snapshot);
            Block block = world.getBlockAt(x, y, z);
            var location = block.getLocation();
            if (StorageCacheUtils.hasSlimefunBlock(location) || block.getType().isAir()) {
                throw new IllegalStateException("Invalid Slimefun restore target at " + location);
            }
            var item = SlimefunItem.getById((String) snapshot.get("id"));
            var physical = block.getState();
            return plugin().getBlockListener().restoreIslandModel(block, item, (Map<?, ?>) snapshot.get("model"))
                    .thenRun(() -> restoreData(block, item, snapshot))
                    .exceptionallyCompose(error -> {
                        plugin().getBlockListener().clearIslandModel(block, item);
                        physical.update(true, false);
                        var data = StorageCacheUtils.getDataContainer(location);
                        if (data == null) {
                            return CompletableFuture.failedFuture(error);
                        }
                        return controller().clearIslandBlock(location, data)
                                .thenCompose(ignored -> CompletableFuture.failedFuture(error));
                    });
        } catch (RuntimeException | LinkageError error) {
            return CompletableFuture.failedFuture(error);
        }
    }

    private static Map<String, Object> snapshotBlock(Location loc, ASlimefunDataContainer record) {
        var item = SlimefunItem.getById(record.getSfId());
        if (item == null) {
            throw new IllegalStateException("Slimefun item unavailable: " + record.getSfId());
        }
        var data = new LinkedHashMap<>(record.getAllData());
        if (record instanceof SlimefunUniversalBlockData) {
            // Reserved fields refer to the old identity and coordinates. The restore creates
            // a new block record and lets the controller initialize them at the destination.
            data.keySet().removeIf(UniversalDataTrait::isReservedKey);
        }
        var contents = record instanceof SlimefunUniversalBlockData universal
                ? universal.getMenuContents() : ((SlimefunBlockData) record).getMenuContents();
        var inventory = new ArrayList<Map<String, Object>>();
        if (contents != null) {
            for (int slot = 0; slot < contents.length; slot++) {
                ItemStack stack = contents[slot];
                if (stack != null && !stack.getType().isAir()) {
                    inventory.add(Map.of("slot", slot, "stack", stack.clone()));
                }
            }
        }
        var result = new LinkedHashMap<>(Map.<String, Object>of(
                "schema", SCHEMA, "x", loc.getBlockX(), "y", loc.getBlockY(), "z", loc.getBlockZ(),
                "id", item.getId(), "data", data, "inventory", inventory,
                "model", plugin().getBlockListener().snapshotIslandModel(loc.getBlock(), item)));
        if (loc.getBlock().getState() instanceof Skull skull && skull.getOwnerProfile() != null) {
            result.put("skull-profile", skull.getOwnerProfile().clone());
        }
        return result;
    }

    private static void restoreData(Block block, SlimefunItem item, Map<String, Object> snapshot) {
        var location = block.getLocation();
        if (block.getState() instanceof Skull skull && snapshot.get("skull-profile") instanceof PlayerProfile profile) {
            skull.setOwnerProfile(profile.clone());
            skull.update(false, false);
        }
        if (Slimefun.getBlockDataService().isTileEntity(block.getType())) {
            Slimefun.getBlockDataService().setBlockData(block, item.getId());
        }
        ASlimefunDataContainer data;
        DirtyChestMenu menu;
        if (item instanceof UniversalBlock) {
            var universal = controller().createUniversalBlock(location, item.getId());
            data = universal;
            menu = universal.getMenu();
        } else {
            var regular = controller().createBlock(location, item.getId());
            data = regular;
            menu = regular.getBlockMenu();
        }
        ((Map<?, ?>) snapshot.get("data")).forEach((key, value) -> data.setData((String) key, (String) value));
        var entries = (List<?>) snapshot.get("inventory");
        if (!entries.isEmpty() && menu == null) {
            throw new IllegalStateException("Cannot restore inventory for " + item.getId());
        }
        if (menu != null) {
            for (Object entry : entries) {
                var fields = (Map<?, ?>) entry;
                int slot = ((Number) fields.get("slot")).intValue();
                if (slot < 0 || slot >= menu.toInventory().getSize() || menu.getPreset().getPresetSlots().contains(slot)) {
                    throw new IllegalArgumentException("Invalid saved inventory slot " + slot + " for " + item.getId());
                }
                menu.toInventory().setItem(slot, ((ItemStack) fields.get("stack")).clone());
            }
            menu.markDirty();
            if (data instanceof SlimefunUniversalBlockData universal) {
                controller().saveUniversalInventory(universal);
            } else {
                controller().saveBlockInventory((SlimefunBlockData) data);
            }
        }
        if (item instanceof HologramProjector) {
            HologramProjector.restoreIslandHologram(block);
        }
        Slimefun.getNetworkManager().updateAllNetworks(location);
    }

    private static <T> CompletableFuture<T> onMain(Supplier<T> operation) {
        var result = new CompletableFuture<T>();
        Runnable task = () -> {
            try {
                result.complete(operation.get());
            } catch (RuntimeException | LinkageError error) {
                result.completeExceptionally(error);
            }
        };
        if (Bukkit.isPrimaryThread()) {
            task.run();
        } else {
            Bukkit.getScheduler().runTask(plugin(), task);
        }
        return result;
    }

    private static Slimefun plugin() {
        return Slimefun.instance();
    }

    private static BlockDataController controller() {
        return Slimefun.getDatabaseManager().getBlockDataController();
    }
}
