package io.github.thebusybiscuit.slimefun4.implementation.listeners;

import city.norain.slimefun4.compatibillty.CompatibilityUtil;
import com.xzavier0722.mc.plugin.slimefun4.storage.callback.IAsyncReadCallback;
import com.xzavier0722.mc.plugin.slimefun4.storage.controller.ASlimefunDataContainer;
import com.xzavier0722.mc.plugin.slimefun4.storage.controller.attributes.UniversalBlock;
import com.xzavier0722.mc.plugin.slimefun4.storage.util.StorageCacheUtils;
import dev.lone.itemsadder.api.CustomBlock;
import dev.lone.itemsadder.api.CustomFurniture;
import dev.lone.itemsadder.api.Events.CustomBlockBreakEvent;
import dev.lone.itemsadder.api.Events.FurnitureBreakEvent;
import dev.lone.itemsadder.api.Events.ItemsAdderLoadDataEvent;
import io.github.bakedlibs.dough.protection.Interaction;
import io.github.thebusybiscuit.slimefun4.api.MinecraftVersion;
import io.github.thebusybiscuit.slimefun4.api.events.ExplosiveToolBreakBlocksEvent;
import io.github.thebusybiscuit.slimefun4.api.events.SlimefunBlockBreakEvent;
import io.github.thebusybiscuit.slimefun4.api.events.SlimefunBlockPlaceEvent;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun4.core.attributes.NotPlaceable;
import io.github.thebusybiscuit.slimefun4.core.attributes.rotations.NotCardinallyRotatable;
import io.github.thebusybiscuit.slimefun4.core.attributes.rotations.NotDiagonallyRotatable;
import io.github.thebusybiscuit.slimefun4.core.attributes.rotations.NotRotatable;
import io.github.thebusybiscuit.slimefun4.core.handlers.BlockBreakHandler;
import io.github.thebusybiscuit.slimefun4.core.handlers.BlockPlaceHandler;
import io.github.thebusybiscuit.slimefun4.core.handlers.ToolUseHandler;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import io.github.thebusybiscuit.slimefun4.integrations.PlacedModelRegistry;
import io.github.thebusybiscuit.slimefun4.integrations.PlacedModelRegistry.Mode;
import io.github.thebusybiscuit.slimefun4.integrations.PlacedModelRegistry.Selection;
import io.github.thebusybiscuit.slimefun4.utils.compatibility.VersionedEnchantment;
import io.github.thebusybiscuit.slimefun4.utils.tags.SlimefunTag;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import javax.annotation.ParametersAreNonnullByDefault;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.Rotatable;
import org.bukkit.block.data.type.Sapling;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.EventPriority;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

/**
 * The {@link BlockListener} is responsible for listening to the {@link BlockPlaceEvent}
 * and {@link BlockBreakEvent}.
 *
 * @author TheBusyBiscuit
 * @author Linox
 * @author Patbox
 *
 * @see BlockPlaceHandler
 * @see BlockBreakHandler
 * @see ToolUseHandler
 *
 */
public class BlockListener implements Listener {

    private static final BlockFace[] CARDINAL_BLOCKFACES = new BlockFace[] {
        BlockFace.WEST, BlockFace.EAST, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.DOWN, BlockFace.UP
    };
    private static final List<BlockFace> FRONT_FACINGS = List.of(BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST);

    private final Slimefun plugin;
    private final NamespacedKey placedModelKey;
    private final NamespacedKey furnitureAnchorKey;
    private final NamespacedKey solarFurnitureAnchorKey;
    private final Set<Location> pendingFurniture = new HashSet<>();

    public BlockListener(@Nonnull Slimefun plugin) {
        this.plugin = plugin;
        this.placedModelKey = new NamespacedKey(plugin, "placed_item_model");
        this.furnitureAnchorKey = new NamespacedKey(plugin, "placed_furniture_anchor");
        this.solarFurnitureAnchorKey = new NamespacedKey(plugin, "solar_furniture_anchor");
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        // ItemsAdder also soft-depends on Slimefun and may be enabled after it.
        Bukkit.getScheduler().runTask(plugin, () -> {
            var manager = plugin.getServer().getPluginManager();
            if (manager.isPluginEnabled("ItemsAdder")) {
                try {
                    manager.registerEvents(new ItemsAdderModelListener(), plugin);
                    Slimefun.getPlacedModels().refresh();
                } catch (RuntimeException | LinkageError ex) {
                    plugin.getLogger().log(Level.WARNING, "Could not register the ItemsAdder model break listener", ex);
                }
            }

            // Models placed before this restart: their growth timers were lost with the server.
            for (World world : Bukkit.getWorlds()) {
                resumeSaplingModels(world.getEntities());
            }
        });
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onBlockPlaceExisting(BlockPlaceEvent e) {
        if (!e.canBuild()) {
            return;
        }
        Block block = e.getBlock();
        var loc = block.getLocation();
        if (pendingFurniture.contains(loc)) {
            e.setCancelled(true);
            return;
        }

        // Fixes #2636 - This will solve the "ghost blocks" issue
        if (e.getBlockReplacedState().getType().isAir()) {
            var blockData = StorageCacheUtils.getDataContainer(loc);
            if (blockData != null && blockData.isPendingRemove()) {
                e.setCancelled(true);
                return;
            }

            SlimefunItem sfItem = StorageCacheUtils.getSlimefunItem(loc);
            if (sfItem != null) {
                if (findPlacedItemModel(loc) != null) {
                    e.setCancelled(true);
                    return;
                }

                for (ItemStack item : sfItem.getDrops()) {
                    if (item != null && !item.getType().isAir()) {
                        block.getWorld().dropItemNaturally(block.getLocation(), item);
                    }
                }

                Slimefun.getDatabaseManager().getBlockDataController().removeBlock(loc);

                if (SlimefunItem.getByItem(e.getItemInHand()) != null) {
                    // Due to the delay of #clearBlockInfo, new sf block info will also be cleared. Set
                    // cancelled.
                    e.setCancelled(true);
                }
            }
        } else if (StorageCacheUtils.hasSlimefunBlock(loc)) {
            // If there is no air (e.g. grass) then don't let the block be placed
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onExplosiveToolBlockBreak(ExplosiveToolBreakBlocksEvent e) {
        for (Block block : e.getAdditionalBlocks()) {
            checkForSensitiveBlockAbove(e.getPlayer(), block, e.getItemInHand());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent e) {
        if (!e.canBuild()) {
            return;
        }
        ItemStack item = e.getItemInHand();
        SlimefunItem sfItem = SlimefunItem.getByItem(item);

        if (sfItem != null && !(sfItem instanceof NotPlaceable)) {
            // Fixes #994, should check placed block is equals to item material or not.
            if (item.getType() != e.getBlock().getType()) {
                if (item.getType()
                        != CompatibilityUtil.getPlacementMaterial(e.getBlock().getBlockData())) {
                    return;
                }
            }

            if (!sfItem.canUse(e.getPlayer(), true)) {
                e.setCancelled(true);
            } else {
                var block = e.getBlock();

                optimizePlacement(sfItem, block, e.getPlayer().getLocation());

                var placeEvent = new SlimefunBlockPlaceEvent(e.getPlayer(), item, block, sfItem);
                Bukkit.getPluginManager().callEvent(placeEvent);

                if (placeEvent.isCancelled()) {
                    e.setCancelled(true);
                } else {
                    var selection = Slimefun.getPlacedModels().resolve(sfItem, block.getType());
                    if (selection.mode() == Mode.FURNITURE) {
                        scheduleFurniturePlacement(e, sfItem, selection.id());
                    } else {
                        registerPlacement(e, sfItem);
                        schedulePlacedItemModel(e, sfItem, selection);
                    }
                }
            }
        }
    }

    private void registerPlacement(BlockPlaceEvent event, SlimefunItem item) {
        Block block = event.getBlockPlaced();
        if (Slimefun.getBlockDataService().isTileEntity(block.getType())) {
            Slimefun.getBlockDataService().setBlockData(block, item.getId());
        }

        var controller = Slimefun.getDatabaseManager().getBlockDataController();
        if (item instanceof UniversalBlock) {
            controller.createUniversalBlock(block.getLocation(), item.getId());
        } else {
            controller.createBlock(block.getLocation(), item.getId());
        }

        item.callItemHandler(BlockPlaceHandler.class, handler -> handler.onPlayerPlace(event));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent e) {
        if (pendingFurniture.contains(e.getBlock().getLocation())) {
            e.setCancelled(true);
            return;
        }

        // Simply ignore any events that were faked by other plugins
        if (Slimefun.getIntegrations().isEventFaked(e)) {
            return;
        }

        // Also ignore custom blocks which were placed by other plugins
        if (Slimefun.getIntegrations().isCustomBlock(e.getBlock())
                && !StorageCacheUtils.hasSlimefunBlock(e.getBlock().getLocation())) {
            return;
        }

        // ItemsAdder applies its mining rules before firing CustomBlockBreakEvent.
        Block block = e.getBlock();
        if (block.getType() == Material.NOTE_BLOCK
                && isSlimefunNoteBlock(block, StorageCacheUtils.getSlimefunItem(block.getLocation()))
                && hasRegisteredItemsAdderBlock(block)) {
            return;
        }

        processBlockBreak(e);
    }

    private void processBlockBreak(BlockBreakEvent e) {
        var heldItem = e.getPlayer().getInventory().getItemInMainHand();
        var block = e.getBlock();
        var blockData = StorageCacheUtils.getDataContainer(block.getLocation());
        var sfItem = blockData == null ? null : SlimefunItem.getById(blockData.getSfId());

        // If there is a Slimefun Block here, call our BreakEvent and, if cancelled, cancel this event
        // and return
        if (blockData != null) {
            SlimefunBlockBreakEvent breakEvent =
                    new SlimefunBlockBreakEvent(e.getPlayer(), heldItem, e.getBlock(), sfItem);
            Bukkit.getPluginManager().callEvent(breakEvent);

            if (breakEvent.isCancelled()) {
                e.setCancelled(true);
                return;
            }
        }

        List<ItemStack> drops = new ArrayList<>();

        if (!heldItem.getType().isAir()) {
            int fortune = getBonusDropsWithFortune(heldItem, e.getBlock());
            callToolHandler(e, heldItem, fortune, drops);
        }

        if (!e.isCancelled()) {
            // Checks for Slimefun sensitive blocks above, using Slimefun Tags
            // TODO: merge this with the vanilla sensitive block check (when 1.18- is dropped)
            checkForSensitiveBlockAbove(e.getPlayer(), e.getBlock(), heldItem);

            if (blockData == null || blockData.isPendingRemove()) {
                dropItems(e, heldItem, block, sfItem, drops);
                return;
            }

            blockData.setPendingRemove(true);

            if (!blockData.isDataLoaded()) {
                e.setDropItems(false);
                var type = block.getType();
                StorageCacheUtils.executeAfterLoad(
                        blockData,
                        () -> {
                            callBlockHandler(e, heldItem, drops);
                            if (e.isCancelled()) {
                                block.setType(type);
                                blockData.setPendingRemove(false);
                                return;
                            }
                            e.setDropItems(true);
                            dropItems(e, heldItem, block, sfItem, drops);
                        },
                        true);
                return;
            }

            callBlockHandler(e, heldItem, drops);
            if (e.isCancelled()) {
                blockData.setPendingRemove(false);
            }
            dropItems(e, heldItem, block, sfItem, drops);

            // Checks for vanilla sensitive blocks everywhere
            // checkForSensitiveBlocks(e.getBlock(), 0, e.isDropItems());
        }
    }

    @ParametersAreNonnullByDefault
    private void callToolHandler(BlockBreakEvent e, ItemStack item, int fortune, List<ItemStack> drops) {
        SlimefunItem tool = SlimefunItem.getByItem(item);

        if (tool != null) {
            if (tool.canUse(e.getPlayer(), true)) {
                tool.callItemHandler(ToolUseHandler.class, handler -> handler.onToolUse(e, item, fortune, drops));
            } else {
                e.setCancelled(true);
            }
        }
    }

    @ParametersAreNonnullByDefault
    private void callBlockHandler(BlockBreakEvent e, ItemStack item, List<ItemStack> drops) {
        var loc = e.getBlock().getLocation();
        SlimefunItem sfItem = StorageCacheUtils.getSlimefunItem(loc);

        if (sfItem != null && !sfItem.useVanillaBlockBreaking()) {
            sfItem.callItemHandler(BlockBreakHandler.class, handler -> handler.onPlayerBreak(e, item, drops));

            if (e.isCancelled()) {
                return;
            }

            drops.addAll(sfItem.getDrops());
            Slimefun.getDatabaseManager().getBlockDataController().removeBlock(loc);
        }
    }

    @ParametersAreNonnullByDefault
    private void dropItems(
            BlockBreakEvent e, ItemStack item, Block block, @Nullable SlimefunItem sfBlock, List<ItemStack> drops) {
        if (!e.isCancelled() && sfBlock != null) {
            if (isSlimefunNoteBlock(block, sfBlock)) {
                removeItemsAdderBlock(block);
            }
            removePlacedItemModel(block.getLocation());
        }

        if (!drops.isEmpty()) {
            // TODO: properly support loading inventories within unit tests
            if (!Slimefun.instance().isUnitTest()) {
                // Notify plugins like CoreProtect
                Slimefun.getProtectionManager().logAction(e.getPlayer(), block, Interaction.BREAK_BLOCK);
            }

            // Fixes #2560
            if (e.isDropItems()) {
                // Disable slimefun block drops in vanilla way
                if (sfBlock != null) {
                    e.setDropItems(false);
                }

                // The list only contains other drops, not those from the block itself, so we still need to handle those
                for (ItemStack drop : drops) {
                    // Prevent null or air from being dropped
                    if (drop != null && drop.getType() != Material.AIR) {
                        if (e.getPlayer().getGameMode() != GameMode.CREATIVE
                                || Slimefun.getCfg().getBoolean("options.drop-block-creative")) {
                            block.getWorld().dropItemNaturally(block.getLocation(), drop);
                            drop.setAmount(0);
                        }
                    }
                }
            }
        }
    }

    /**
     * Item models only affect an ItemStack; Minecraft discards them when that stack becomes a block.
     * Use the registered model only once the original Slimefun placement has completed.
     */
    private void schedulePlacedItemModel(BlockPlaceEvent event, SlimefunItem sfItem, Selection selection) {
        Block block = event.getBlockPlaced();
        Material placedType = block.getType();
        if (selection.mode() == Mode.VANILLA) {
            return;
        }

        Location location = block.getLocation();
        float yaw = Math.round(event.getPlayer().getLocation().getYaw() / 90.0F) * 90.0F;
        var placedData = StorageCacheUtils.getDataContainer(location);

        Bukkit.getScheduler().runTask(plugin, () -> {
            if (event.isCancelled() || !event.canBuild() || block.getType() != placedType
                    || placedData == null || placedData.isPendingRemove()
                    || placedData != StorageCacheUtils.getDataContainer(location)) {
                return;
            }

            removePlacedItemModel(location);

            if (selection.mode() == Mode.REAL_NOTE) {
                placeRealNoteBlock(block, selection.id(), sfItem.getId(), yaw);
                return;
            }

            var renderedItem = resolvePlacedModel(sfItem, selection.id());
            if (renderedItem != null) {
                boolean overlay = selection.mode() == Mode.OVERLAY;
                spawnItemDisplay(block, renderedItem, yaw, overlay);
                if (!overlay) {
                    scheduleSaplingGrowthIfApplicable(location, sfItem);
                }
            }
        });
    }

    private void scheduleFurniturePlacement(BlockPlaceEvent event, SlimefunItem item, String modelId) {
        Block block = event.getBlockPlaced();
        Material placedType = block.getType();
        BlockState replaced = event.getBlockReplacedState();
        Location location = block.getLocation();
        if (!pendingFurniture.add(location)) {
            event.setCancelled(true);
            return;
        }

        Player player = event.getPlayer();
        ItemStack usedItem = event.getItemInHand().clone();
        // Vanilla consumes the item before ItemsAdder runs on the next tick.
        ItemStack refund = player.getGameMode() == GameMode.CREATIVE ? null : usedItem.asOne();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (event.isCancelled() || !event.canBuild() || block.getType() != placedType
                    || StorageCacheUtils.hasSlimefunBlock(location)) {
                pendingFurniture.remove(location);
                return;
            }

            removePlacedItemModel(location);
            CustomFurniture furniture = spawnItemsAdderFurniture(block, modelId);
            if (furniture == null) {
                pendingFurniture.remove(location);
                rejectFurniturePlacement(replaced, player, refund);
                return;
            }

            // ItemsAdder can create the hitbox after returning the entity. Initialize the
            // machine only once both are present, so a failed placement never starts its handlers or ticker.
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                pendingFurniture.remove(location);
                if (StorageCacheUtils.hasSlimefunBlock(location)) {
                    return;
                }

                if (furniture.getEntity().isValid() && (block.getType() == Material.BARRIER || block.getType().isSolid())) {
                    var placement = new BlockPlaceEvent(
                            block, replaced, event.getBlockAgainst(), usedItem, player, true, event.getHand());
                    try {
                        registerPlacement(placement, item);
                        if (!placement.isCancelled() && placement.canBuild()) {
                            return;
                        }
                    } catch (RuntimeException | LinkageError ex) {
                        plugin.getLogger().log(Level.WARNING, "Could not register Slimefun furniture " + modelId, ex);
                    }
                    Slimefun.getDatabaseManager().getBlockDataController().removeBlock(location);
                }

                removeFailedFurniture(furniture, location);
                rejectFurniturePlacement(replaced, player, refund);
            }, 2L);
        });
    }

    private void rejectFurniturePlacement(BlockState replaced, Player player, @Nullable ItemStack refund) {
        replaced.update(true, false);
        if (refund != null) {
            if (player.isOnline()) {
                for (ItemStack extra : player.getInventory().addItem(refund).values()) {
                    player.getWorld().dropItem(player.getLocation(), extra, drop -> drop.setOwner(player.getUniqueId()));
                }
            } else {
                Location location = replaced.getLocation();
                location.getWorld().dropItemNaturally(location, refund, drop -> drop.setOwner(player.getUniqueId()));
            }
        }
        if (player.isOnline()) {
            Slimefun.getLocalization().sendMessage(player, "messages.furniture-placement-failed", true);
        }
    }

    private void spawnItemDisplay(Block block, ItemStack renderedItem, float yaw, boolean overlay) {
        Location location = block.getLocation();
        Location displayLocation = location.clone().add(0.5, 0.5, 0.5);
        displayLocation.setYaw(yaw);
        block.getWorld().spawn(displayLocation, ItemDisplay.class, entity -> {
            entity.setItemStack(renderedItem);
            entity.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
            entity.setGravity(false);
            entity.setInvulnerable(true);
            entity.setPersistent(true);
            entity.getPersistentDataContainer()
                    .set(placedModelKey, PersistentDataType.STRING, locationKey(location));
        });
        if (!overlay) {
            // Keep the original Slimefun storage location clickable while hiding the vanilla model.
            block.setType(Material.BARRIER, false);
        }
    }

    private static final int SAPLING_GROWTH_CHANCE = 200;
    private final Map<Location, BukkitTask> saplingGrowth = new HashMap<>();

    private void placeRealNoteBlock(Block block, String modelId, String slimefunId, float yaw) {
        if (!Bukkit.getPluginManager().isPluginEnabled("ItemsAdder")) {
            return;
        }

        BlockData originalData = block.getBlockData();
        BlockFace facing = switch (originalData) {
            case Directional directional -> directional.getFacing();
            case Rotatable rotatable -> rotatable.getRotation().getOppositeFace();
            default -> FRONT_FACINGS.get(Math.floorMod(Math.round(yaw / 90.0F), FRONT_FACINGS.size()));
        };
        String variant = Slimefun.getPlacedModels().noteVariant(modelId, facing);
        if (variant == null) {
            return;
        }
        placeRealNoteVariant(block, variant, slimefunId);
    }

    private boolean placeRealNoteVariant(Block block, String variant, String slimefunId) {
        BlockState original = block.getState();
        boolean converted = false;
        try {
            // Check the actual block registry without ItemsAdder's item-wrapping lookup.
            var data = CustomBlock.getBaseBlockData(variant);
            if (data == null || data.getMaterial() != Material.NOTE_BLOCK) {
                return false;
            }
            block.setType(Material.AIR, false);
            CustomBlock.place(variant, block.getLocation());
            if (block.getType() == Material.NOTE_BLOCK
                    && variant.equals(CustomBlock.Advanced.getInCustomRegion(block.getLocation()))) {
                block.getChunk().getPersistentDataContainer()
                        .set(realNotePlacementKey(block), PersistentDataType.STRING, slimefunId);
                converted = true;
            }
        } catch (RuntimeException | LinkageError ex) {
            plugin.getLogger().log(Level.WARNING, "Could not place ItemsAdder model " + variant, ex);
        } finally {
            if (!converted) {
                if (hasRegisteredItemsAdderBlock(block)) {
                    removeItemsAdderBlock(block);
                }
                original.update(true, false);
            }
        }
        return converted;
    }

    public Map<String, Object> snapshotIslandModel(Block block, SlimefunItem item) {
        Entity entity = findPlacedItemModel(block.getLocation());
        if (entity != null) {
            if (entity.getPersistentDataContainer().has(furnitureAnchorKey)
                    || entity.getPersistentDataContainer().has(solarFurnitureAnchorKey)) {
                if (!Bukkit.getPluginManager().isPluginEnabled("ItemsAdder")) {
                    throw new IllegalStateException("ItemsAdder is unavailable at " + block.getLocation());
                }
                var furniture = CustomFurniture.byAlreadySpawned(entity);
                if (furniture == null) {
                    throw new IllegalStateException("Unknown furniture at " + block.getLocation());
                }
                return Map.of("mode", "furniture", "id", furniture.getNamespacedID());
            }
            if (entity instanceof ItemDisplay display) {
                return Map.of("mode", block.getType() == Material.BARRIER ? "display" : "overlay",
                        "item", display.getItemStack().clone(), "yaw", entity.getLocation().getYaw());
            }
        }
        if (isSlimefunNoteBlock(block, item) && hasRegisteredItemsAdderBlock(block)) {
            return Map.of("mode", "note", "id", CustomBlock.Advanced.getInCustomRegion(block.getLocation()));
        }
        if (block.getType() == Material.BARRIER && item.getItem().getType() != Material.BARRIER) {
            throw new IllegalStateException("Missing model for " + item.getId() + " at " + block.getLocation());
        }
        return Map.of();
    }

    public void clearIslandModel(Block block, @Nullable SlimefunItem item) {
        if (isSlimefunNoteBlock(block, item) && hasRegisteredItemsAdderBlock(block)) {
            removeItemsAdderBlock(block);
        }
        removePlacedItemModel(block.getLocation());
    }

    public void validateIslandModel(Map<?, ?> model) {
        if (model.isEmpty()) {
            return;
        }
        boolean available = switch ((String) model.get("mode")) {
            case "note" -> Bukkit.getPluginManager().isPluginEnabled("ItemsAdder")
                    && model.get("id") instanceof String id && CustomBlock.isInRegistry(id);
            case "furniture" -> Bukkit.getPluginManager().isPluginEnabled("ItemsAdder")
                    && CustomFurniture.getNamespacedIdsInRegistry().contains(model.get("id"));
            case "display", "overlay" -> model.get("item") instanceof ItemStack && model.get("yaw") instanceof Number;
            default -> false;
        };
        if (!available) {
            throw new IllegalStateException("Placed model unavailable: " + model.get("id"));
        }
    }

    public CompletableFuture<Void> restoreIslandModel(Block block, SlimefunItem item, Map<?, ?> model) {
        if (model.isEmpty()) {
            return CompletableFuture.completedFuture(null);
        }
        switch ((String) model.get("mode")) {
            case "note":
                if (Bukkit.getPluginManager().isPluginEnabled("ItemsAdder")
                        && placeRealNoteVariant(block, (String) model.get("id"), item.getId())) {
                    return CompletableFuture.completedFuture(null);
                }
                break;
            case "display", "overlay":
                float yaw = ((Number) model.get("yaw")).floatValue();
                boolean overlay = "overlay".equals(model.get("mode"));
                spawnItemDisplay(block, ((ItemStack) model.get("item")).clone(), yaw, overlay);
                if (!overlay) {
                    scheduleSaplingGrowthIfApplicable(block.getLocation(), item);
                }
                return CompletableFuture.completedFuture(null);
            case "furniture":
                var furniture = spawnItemsAdderFurniture(block, (String) model.get("id"));
                if (furniture != null) {
                    var result = new CompletableFuture<Void>();
                    Bukkit.getScheduler().runTaskLater(plugin, () -> {
                        if (furniture.getEntity().isValid() && (block.getType() == Material.BARRIER || block.getType().isSolid())) {
                            result.complete(null);
                        } else {
                            removeFailedFurniture(furniture, block.getLocation());
                            result.completeExceptionally(new IllegalStateException("Furniture refused at " + block.getLocation()));
                        }
                    }, 2L);
                    return result;
                }
                break;
            default:
                break;
        }
        return CompletableFuture.failedFuture(new IllegalStateException("Could not restore the model at " + block.getLocation()));
    }

    private boolean isSlimefunNoteBlock(Block block, @Nullable SlimefunItem item) {
        if (block.getType() != Material.NOTE_BLOCK || item == null) {
            return false;
        }

        // Keep ownership after a configuration reload and recognize placements from older builds.
        return Slimefun.getPlacedModels().supportsRealNote(item)
                || item.getId().equals(block.getChunk().getPersistentDataContainer()
                        .get(realNotePlacementKey(block), PersistentDataType.STRING));
    }

    private NamespacedKey realNotePlacementKey(Block block) {
        return new NamespacedKey(plugin, "placed_note/" + (block.getX() & 15) + '/' + block.getY() + '/' + (block.getZ() & 15));
    }

    private boolean hasRegisteredItemsAdderBlock(Block block) {
        if (!Bukkit.getPluginManager().isPluginEnabled("ItemsAdder")) {
            return false;
        }
        try {
            String id = CustomBlock.Advanced.getInCustomRegion(block.getLocation());
            return id != null && CustomBlock.isInRegistry(id);
        } catch (RuntimeException | LinkageError ex) {
            plugin.getLogger().log(Level.FINE, "Could not identify ItemsAdder block at " + block.getLocation(), ex);
            return false;
        }
    }

    private void removeItemsAdderBlock(Block block) {
        try {
            if (Bukkit.getPluginManager().isPluginEnabled("ItemsAdder")) {
                CustomBlock.Advanced.removeFromCustomRegion(block.getLocation());
                CustomBlock.remove(block.getLocation());
            }
        } catch (RuntimeException | LinkageError ex) {
            plugin.getLogger().log(Level.WARNING, "Could not remove ItemsAdder block at " + block.getLocation(), ex);
        } finally {
            block.getChunk().getPersistentDataContainer().remove(realNotePlacementKey(block));
            if (!block.getType().isAir()) {
                block.setType(Material.AIR, false);
            }
        }
    }

    @Nullable
    private CustomFurniture spawnItemsAdderFurniture(Block block, String namespacedId) {
        if (!Bukkit.getPluginManager().isPluginEnabled("ItemsAdder")) {
            return null;
        }

        Location location = block.getLocation();
        CustomFurniture furniture = null;
        try {
            if (!CustomFurniture.getNamespacedIdsInRegistry().contains(namespacedId)) {
                return null;
            }

            // ItemsAdder expects an empty target and creates its own solid hitbox from the YAML definition.
            block.setType(Material.AIR, false);
            furniture = CustomFurniture.spawn(namespacedId, block);
            if (furniture == null || furniture.getEntity() == null) {
                return null;
            }

            Entity entity = furniture.getEntity();
            var data = entity.getPersistentDataContainer();
            data.set(placedModelKey, PersistentDataType.STRING, locationKey(location));
            data.set(furnitureAnchorKey, PersistentDataType.INTEGER_ARRAY,
                    new int[] {block.getX(), block.getY(), block.getZ()});
            return furniture;
        } catch (RuntimeException | LinkageError ex) {
            plugin.getLogger().log(Level.WARNING, "Could not place ItemsAdder furniture " + namespacedId, ex);
            if (furniture != null) {
                removeFailedFurniture(furniture, location);
            }
            return null;
        }
    }

    private void removeFailedFurniture(CustomFurniture furniture, Location location) {
        try {
            furniture.remove(false);
        } catch (RuntimeException | LinkageError ex) {
            plugin.getLogger().log(Level.WARNING, "Could not clean up ItemsAdder furniture at " + location, ex);
            Entity entity = furniture.getEntity();
            if (entity != null) {
                entity.remove();
            }
        }
    }

    private final class ItemsAdderModelListener implements Listener {

        @EventHandler
        public void onItemsAdderLoad(ItemsAdderLoadDataEvent event) {
            Bukkit.getScheduler().runTask(plugin, Slimefun.getPlacedModels()::refresh);
        }

        @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
        public void onCustomBlockBreak(CustomBlockBreakEvent event) {
            Block block = event.getBlock();
            var data = StorageCacheUtils.getBlock(block.getLocation());
            if (data == null || !isSlimefunNoteBlock(block, SlimefunItem.getById(data.getSfId()))) {
                return;
            }

            // Prevent the decorative ItemsAdder stack from dropping separately.
            event.setCancelled(true);
            Player player = event.getPlayer();
            if (!data.isPendingRemove()
                    && Slimefun.getProtectionManager().hasPermission(player, block, Interaction.BREAK_BLOCK)) {
                processBlockBreak(new BlockBreakEvent(block, player));
            }
        }

        @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
        public void onFurnitureBreak(FurnitureBreakEvent event) {
            Entity entity = event.getBukkitEntity();
            int[] anchor = entity.getPersistentDataContainer()
                    .get(furnitureAnchorKey, PersistentDataType.INTEGER_ARRAY);
            if (anchor == null) {
                anchor = entity.getPersistentDataContainer().get(solarFurnitureAnchorKey, PersistentDataType.INTEGER_ARRAY);
            }
            if (anchor == null || anchor.length != 3) {
                return;
            }

            Block block = entity.getWorld().getBlockAt(anchor[0], anchor[1], anchor[2]);
            if (pendingFurniture.contains(block.getLocation())) {
                event.setCancelled(true);
                return;
            }
            var data = StorageCacheUtils.getDataContainer(block.getLocation());
            if (data == null) {
                return;
            }

            // Slimefun owns the drop and removes the furniture without an ItemsAdder drop.
            event.setCancelled(true);
            Player player = event.getPlayer();
            if (!data.isPendingRemove() && player != null
                    && Slimefun.getProtectionManager().hasPermission(player, block, Interaction.BREAK_BLOCK)) {
                processBlockBreak(new BlockBreakEvent(block, player));
            }
        }
    }

    @Nullable private ItemStack resolvePlacedModel(SlimefunItem sfItem, String id) {
        ItemStack model = Slimefun.getPlacedModels().itemModel(id);
        if (model != null) {
            return model;
        }

        if (Slimefun.getItemTextureService().isActive()
                && Slimefun.getItemTextureService().getModelData(sfItem.getId()) != 0) {
            ItemStack item = sfItem.getItem().clone();
            item.setAmount(1);
            Slimefun.getItemTextureService().setTexture(item, sfItem.getId());
            return item;
        }

        return null;
    }

    private void removePlacedItemModel(Location location) {
        Entity entity = findPlacedItemModel(location);
        if (entity == null) {
            return;
        }

        if (!Bukkit.getPluginManager().isPluginEnabled("ItemsAdder")) {
            entity.remove();
            return;
        }

        try {
            CustomFurniture furniture = CustomFurniture.byAlreadySpawned(entity);
            if (furniture != null) {
                furniture.remove(false);
            } else {
                entity.remove();
            }
        } catch (RuntimeException | LinkageError ex) {
            plugin.getLogger().log(Level.WARNING, "Could not remove ItemsAdder furniture at " + location, ex);
            entity.remove();
        }
    }

    @Nullable private Entity findPlacedItemModel(Location location) {
        String expectedKey = locationKey(location);
        Location centre = location.clone().add(0.5, 0.5, 0.5);

        for (Entity entity : location.getWorld().getNearbyEntities(centre, 0.75, 0.75, 0.75)) {
            if (expectedKey.equals(entity.getPersistentDataContainer()
                            .get(placedModelKey, PersistentDataType.STRING))) {
                return entity;
            }
        }
        return null;
    }

    private String locationKey(Location location) {
        return location.getWorld().getUID() + ":" + location.getBlockX() + ':' + location.getBlockY() + ':'
                + location.getBlockZ();
    }

    /**
     * A model on a barrier can never grow, because Minecraft only ticks real saplings.
     * Grow it ourselves: turn the barrier back into the sapling for one call so that
     * vanilla and the addons (ExoticGarden and friends) grow the tree as if the sapling had been
     * there all along.
     */
    private void scheduleSaplingGrowth(Location location) {
        if (saplingGrowth.containsKey(location)) {
            return;
        }
        saplingGrowth.put(
                location,
                Bukkit.getScheduler()
                        .runTaskTimer(plugin, () -> tickSaplingModel(location), 100L, 20L));
    }

    private void scheduleSaplingGrowthIfApplicable(Location location, @Nullable SlimefunItem item) {
        if (item == null || Tag.SAPLINGS.isTagged(item.getItem().getType())) {
            scheduleSaplingGrowth(location);
        }
    }

    private void cancelSaplingGrowth(Location location) {
        BukkitTask task = saplingGrowth.remove(location);
        if (task != null) {
            task.cancel();
        }
    }

    private void resumeSaplingModels(Iterable<Entity> entities) {
        for (Entity entity : entities) {
            if (entity instanceof ItemDisplay
                    && entity.getPersistentDataContainer().has(placedModelKey, PersistentDataType.STRING)) {
                Block block = entity.getLocation().getBlock();
                Material type = block.getType();
                // Barriers hold models that may need to grow; saplings, air, logs and leaves can hold
                // a leftover model whose growth was interrupted or whose tree grew underneath.
                if (type == Material.BARRIER
                        || type == Material.AIR
                        || Tag.SAPLINGS.isTagged(type)
                        || Tag.LOGS.isTagged(type)
                        || Tag.LEAVES.isTagged(type)) {
                    scheduleSaplingGrowthIfApplicable(
                            block.getLocation(), StorageCacheUtils.getSlimefunItem(block.getLocation()));
                }
            }
        }
    }

    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent e) {
        // Timers live in memory only: restart them for the models of a freshly loaded chunk.
        resumeSaplingModels(e.getEntities());
    }

    private void tickSaplingModel(Location location) {
        if (!location.isWorldLoaded()
                || !location.getWorld().isChunkLoaded(location.getBlockX() >> 4, location.getBlockZ() >> 4)) {
            cancelSaplingGrowth(location);
            return;
        }

        Block block = location.getBlock();
        SlimefunItem item = StorageCacheUtils.getSlimefunItem(location);
        Material blockType = block.getType();
        boolean saplingBlock = Tag.SAPLINGS.isTagged(blockType);
        Entity model = findPlacedItemModel(location);

        if (item == null) {
            // A model without a record above a grown tree or an empty spot is a leftover.
            if (model != null
                    && (blockType == Material.AIR || saplingBlock
                            || Tag.LOGS.isTagged(blockType)
                            || Tag.LEAVES.isTagged(blockType))) {
                removePlacedItemModel(location);
                if (saplingBlock) {
                    block.setType(Material.AIR, false);
                }
            }
            cancelSaplingGrowth(location);
            return;
        }

        if (!Tag.SAPLINGS.isTagged(item.getItem().getType()) || model == null) {
            cancelSaplingGrowth(location);
            return;
        }

        if (saplingBlock) {
            // A growth attempt that was interrupted leaves a real sapling under its model.
            block.setType(Material.BARRIER, false);
        } else if (blockType != Material.BARRIER) {
            cancelSaplingGrowth(location);
            return;
        }

        // Same rate as a vanilla sapling (one attempt every ~3.5 minutes on average) and light.
        if (ThreadLocalRandom.current().nextInt(SAPLING_GROWTH_CHANCE) != 0 || block.getLightLevel() < 9) {
            return;
        }
        attemptSaplingGrowth(block, item);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSaplingModelBonemeal(PlayerInteractEvent e) {
        // Bone meal on a barrier does nothing in vanilla, so the click is ours to handle.
        if (e.getAction() == Action.RIGHT_CLICK_BLOCK && e.getHand() == EquipmentSlot.HAND) {
            useBoneMealOnSaplingModel(e.getPlayer(), e.getItem(), e.getClickedBlock());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSaplingModelBonemealEntity(PlayerInteractEntityEvent e) {
        // A large enough model can catch the crosshair before the block behind it does.
        Entity entity = e.getRightClicked();
        if (e.getHand() == EquipmentSlot.HAND
                && entity.getPersistentDataContainer().has(placedModelKey, PersistentDataType.STRING)) {
            if (useBoneMealOnSaplingModel(e.getPlayer(), e.getPlayer().getInventory().getItemInMainHand(), entity.getLocation().getBlock())) {
                e.setCancelled(true);
            }
        }
    }

    private boolean useBoneMealOnSaplingModel(Player player, @Nullable ItemStack boneMeal, @Nullable Block block) {
        if (boneMeal == null
                || boneMeal.getType() != Material.BONE_MEAL
                || block == null
                || block.getType() != Material.BARRIER) {
            return false;
        }

        Location location = block.getLocation();
        SlimefunItem item = StorageCacheUtils.getSlimefunItem(location);
        if (item == null
                || !Tag.SAPLINGS.isTagged(item.getItem().getType())
                || findPlacedItemModel(location) == null
                || !item.canUse(player, true)) {
            return false;
        }

        if (player.getGameMode() != GameMode.CREATIVE) {
            boneMeal.setAmount(boneMeal.getAmount() - 1);
        }
        player.swingMainHand();
        attemptSaplingGrowth(block, item);
        return true;
    }

    private void attemptSaplingGrowth(Block block, SlimefunItem item) {
        Material saplingType = item.getItem().getType();
        BlockData saplingData;
        try {
            saplingData = Bukkit.createBlockData(saplingType);
        } catch (IllegalArgumentException ex) {
            return;
        }
        if (!(saplingData instanceof Sapling sapling)) {
            return;
        }

        Location location = block.getLocation();
        cancelSaplingGrowth(location);
        // Bone meal only grows a sapling that has reached its last stage.
        sapling.setStage(sapling.getMaximumStage());
        block.setBlockData(saplingData, false);

        try {
            // Vanilla fires BlockFertilizeEvent and StructureGrowEvent on the real sapling, with its
            // real block list, so addons such as ExoticGarden paste their tree exactly as usual.
            block.applyBoneMeal(BlockFace.UP);
        } catch (RuntimeException ex) {
            plugin.getLogger().log(Level.WARNING, "Could not grow the model of " + item.getId(), ex);
        }

        // Addons may finish the paste a tick later; decide on the resulting block, not on the return value.
        Bukkit.getScheduler().runTask(plugin, () -> settleSaplingGrowth(location, item));
    }

    private void settleSaplingGrowth(Location location, SlimefunItem item) {
        Block block = location.getBlock();
        if (block.getType() == Material.BARRIER) {
            return;
        }

        if (block.getType() != item.getItem().getType()) {
            // The tree replaced the sapling: the model and the stale block record go with it.
            removePlacedItemModel(location);
            if (StorageCacheUtils.hasSlimefunBlock(location)) {
                Slimefun.getDatabaseManager().getBlockDataController().removeBlock(location);
            }
            return;
        }

        if (StorageCacheUtils.getSlimefunItem(location) == null) {
            // An addon consumed the record but left the sapling behind.
            block.setType(Material.AIR, false);
            removePlacedItemModel(location);
            return;
        }

        // No room for the tree (or a protection plugin said no): keep waiting as the model.
        block.setType(Material.BARRIER, false);
        scheduleSaplingGrowth(location);
    }

    /**
     * This method checks for a sensitive {@link Block}.
     * Sensitive {@link Block Blocks} are pressure plates or saplings, which should be broken
     * when the block beneath is broken as well.
     *
     * @param player
     *            The {@link Player} who broke this {@link Block}
     * @param block
     *            The {@link Block} that was broken
     * @param item
     *            The {@link ItemStack} that was used to break the {@link Block}
     */
    @ParametersAreNonnullByDefault
    private void checkForSensitiveBlockAbove(Player player, Block block, ItemStack item) {
        Block blockAbove = block.getRelative(BlockFace.UP);

        if (SlimefunTag.SENSITIVE_MATERIALS.isTagged(blockAbove.getType())) {
            var loc = blockAbove.getLocation();
            var blockData = StorageCacheUtils.getDataContainer(loc);
            SlimefunItem sfItem = StorageCacheUtils.getSlimefunItem(loc);

            if (sfItem != null && !sfItem.useVanillaBlockBreaking()) {
                /*
                 * We create a dummy here to pass onto the BlockBreakHandler.
                 * This will set the correct block context.
                 */
                BlockBreakEvent dummyEvent = new BlockBreakEvent(blockAbove, player);
                List<ItemStack> drops = new ArrayList<>(sfItem.getDrops(player));

                var controller = Slimefun.getDatabaseManager().getBlockDataController();
                if (blockData.isDataLoaded()) {
                    sfItem.callItemHandler(
                            BlockBreakHandler.class, handler -> handler.onPlayerBreak(dummyEvent, item, drops));
                    controller.removeBlock(loc);
                    dropItems(dummyEvent, item, block, sfItem, drops);
                } else {
                    blockData.setPendingRemove(true);
                    controller.loadDataAsync(blockData, new IAsyncReadCallback<>() {
                        @Override
                        public boolean runOnMainThread() {
                            return true;
                        }

                        @Override
                        public void onResult(ASlimefunDataContainer result) {
                            sfItem.callItemHandler(
                                    BlockBreakHandler.class, handler -> handler.onPlayerBreak(dummyEvent, item, drops));
                            controller.removeBlock(loc);
                            dropItems(dummyEvent, item, block, sfItem, drops);
                        }
                    });
                }
                blockAbove.setType(Material.AIR);
            }
        }
    }

    /**
     * This method checks recursively for any sensitive blocks
     * that are no longer supported due to this block breaking
     *
     * @param block
     *      The {@link Block} in question
     * @param count
     *      The amount of times this has been recursively called
     */
    // Disabled for now due to #4069 - Servers crashing due to this check
    // There is additionally a second bug with `getMaxChainedNeighborUpdates` not existing in 1.17
    @ParametersAreNonnullByDefault
    private void checkForSensitiveBlocks(Block block, int count, boolean isDropItems) {
        if (count >= Bukkit.getServer().getMaxChainedNeighborUpdates()) {
            return;
        }

        BlockState state = block.getState();
        // We set the block to air to make use of BlockData#isSupported.
        block.setType(Material.AIR, false);
        for (BlockFace face : CARDINAL_BLOCKFACES) {
            if (!isSupported(block.getRelative(face).getBlockData(), block.getRelative(face))) {
                Block relative = block.getRelative(face);
                if (!isDropItems) {
                    for (ItemStack drop : relative.getDrops()) {
                        block.getWorld().dropItemNaturally(relative.getLocation(), drop);
                    }
                }
                checkForSensitiveBlocks(relative, ++count, isDropItems);
            }
        }
        // Set the BlockData back: this makes it so containers and spawners drop correctly. This is a hacky fix.
        block.setBlockData(state.getBlockData(), false);
        state.update(true, false);
    }

    /**
     * This method checks if the {@link BlockData} would be
     * supported at the given {@link Block}.
     *
     * @param blockData
     *      The {@link BlockData} to check
     * @param block
     *      The {@link Block} the {@link BlockData} would be at
     * @return
     *      Whether the {@link BlockData} would be supported at the given {@link Block}
     */
    @ParametersAreNonnullByDefault
    private boolean isSupported(BlockData blockData, Block block) {
        if (Slimefun.getMinecraftVersion().isAtLeast(MinecraftVersion.MINECRAFT_1_19)) {
            return blockData.isSupported(block);
        } else {
            // TODO: Make 1.16-1.18 version. BlockData::isSupported is 1.19+.
            return true;
        }
    }

    private int getBonusDropsWithFortune(@Nullable ItemStack item, @Nonnull Block b) {
        int amount = 1;

        if (item != null && !item.getType().isAir() && item.hasItemMeta()) {
            /*
             * Small performance optimization:
             * ItemStack#getEnchantmentLevel() calls ItemStack#getItemMeta(), so if
             * we are handling more than one Enchantment, we should access the ItemMeta
             * directly and reuse it.
             */
            ItemMeta meta = item.getItemMeta();
            int fortuneLevel = meta.getEnchantLevel(VersionedEnchantment.FORTUNE);

            if (fortuneLevel > 0 && !meta.hasEnchant(Enchantment.SILK_TOUCH)) {
                Random random = ThreadLocalRandom.current();

                amount = Math.max(1, random.nextInt(fortuneLevel + 2) - 1);
                amount = (b.getType() == Material.LAPIS_ORE ? 4 + random.nextInt(5) : 1) * (amount + 1);
            }
        }

        return amount;
    }

    // Decorative assistance for placing rotatable items (such as player heads)
    private void optimizePlacement(SlimefunItem sfItem, Block block, Location l) {
        if (block.getBlockData() instanceof Rotatable rotatable
                && !(rotatable.getRotation() == BlockFace.UP || rotatable.getRotation() == BlockFace.DOWN)) {
            BlockFace rotation = null;

            if (sfItem instanceof NotCardinallyRotatable && sfItem instanceof NotDiagonallyRotatable) {
                rotation = BlockFace.NORTH;
            } else if (sfItem instanceof NotRotatable notRotatable) {
                rotation = notRotatable.getRotation();
            } else if (sfItem instanceof NotCardinallyRotatable notRotatable) {
                rotation = notRotatable.getRotation(Location.normalizeYaw(l.getYaw()));
            } else if (sfItem instanceof NotDiagonallyRotatable notRotatable) {
                rotation = notRotatable.getRotation(Location.normalizeYaw(l.getYaw()));
            }

            if (rotation != null) {
                rotatable.setRotation(rotation);
                block.setBlockData(rotatable);
            }
        }
    }
}
