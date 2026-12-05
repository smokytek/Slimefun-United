package io.github.thebusybiscuit.slimefun4.implementation.items.blocks;

import com.xzavier0722.mc.plugin.slimefun4.storage.controller.SlimefunBlockData;
import com.xzavier0722.mc.plugin.slimefun4.storage.controller.SlimefunUniversalBlockData;
import com.xzavier0722.mc.plugin.slimefun4.storage.util.StorageCacheUtils;
import io.github.bakedlibs.dough.inventory.InvUtils;
import io.github.bakedlibs.dough.protection.Interaction;
import io.github.thebusybiscuit.slimefun4.api.items.ItemGroup;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItemStack;
import io.github.thebusybiscuit.slimefun4.api.recipes.RecipeType;
import io.github.thebusybiscuit.slimefun4.core.handlers.BlockPlaceHandler;
import io.github.thebusybiscuit.slimefun4.core.handlers.BlockUseHandler;
import io.github.thebusybiscuit.slimefun4.core.multiblocks.MultiBlockMachine;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import io.github.thebusybiscuit.slimefun4.implementation.handlers.VanillaInventoryDropHandler;
import io.papermc.lib.PaperLib;
import java.util.Optional;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import javax.annotation.ParametersAreNonnullByDefault;
import me.mrCookieSlime.Slimefun.Objects.handlers.BlockTicker;
import me.mrCookieSlime.Slimefun.api.inventory.BlockMenuPreset;
import me.mrCookieSlime.Slimefun.api.inventory.DirtyChestMenu;
import me.mrCookieSlime.Slimefun.api.item_transport.ItemTransportFlow;
import org.apache.commons.lang3.ArrayUtils;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.Chest;
import org.bukkit.block.Furnace;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

/**
 * Collects products from multiblock machines and adjacent Slimefun machines with export slots.
 *
 * @author TheBusyBiscuit
 *
 * @see MultiBlockMachine
 *
 */
public class OutputChest extends SlimefunItem {

    private static final String OWNER = "owner";

    // @formatter:off
    private static final BlockFace[] possibleFaces = {
        BlockFace.UP, BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST
    };
    private static final BlockFace[] machineFaces = {
        BlockFace.DOWN, BlockFace.UP, BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST
    };

    // @formatter:on

    @ParametersAreNonnullByDefault
    public OutputChest(ItemGroup itemGroup, SlimefunItemStack item, RecipeType recipeType, ItemStack[] recipe) {
        super(itemGroup, item, recipeType, recipe);

        addItemHandler(new VanillaInventoryDropHandler<>(Chest.class), new BlockPlaceHandler(false) {
            @Override
            public void onPlayerPlace(BlockPlaceEvent event) {
                StorageCacheUtils.setData(
                        event.getBlock().getLocation(), OWNER, event.getPlayer().getUniqueId().toString());
            }
        }, (BlockUseHandler) event -> event.getClickedBlock().ifPresent(block -> {
            // Chests already placed when upgrading acquire an owner on the next authorized use.
            var data = StorageCacheUtils.getBlock(block.getLocation());
            if (data != null && data.isDataLoaded() && data.getData(OWNER) == null
                    && Slimefun.getProtectionManager().hasPermission(event.getPlayer(), block, Interaction.PLACE_BLOCK)) {
                data.setData(OWNER, event.getPlayer().getUniqueId().toString());
            }
        }), new BlockTicker() {
            @Override
            public boolean isSynchronized() {
                return true;
            }

            @Override
            public void tick(Block block, SlimefunItem item, SlimefunBlockData data) {
                collectOutputs(block, data);
            }
        });
    }

    private static void collectOutputs(Block block, SlimefunBlockData data) {
        String ownerId = data.getData(OWNER);
        if (ownerId == null || block.getType() != Material.CHEST
                || !(PaperLib.getBlockState(block, false).getState() instanceof Chest chest)) {
            return;
        }

        OfflinePlayer owner = Bukkit.getOfflinePlayer(UUID.fromString(ownerId));
        var protection = Slimefun.getProtectionManager();
        if (!protection.hasPermission(owner, block, Interaction.INTERACT_BLOCK)) {
            return;
        }

        Inventory target = chest.getBlockInventory();
        for (BlockFace face : machineFaces) {
            Block machine = block.getRelative(face);
            if (!machine.getWorld().isChunkLoaded(machine.getX() >> 4, machine.getZ() >> 4)) {
                continue;
            }

            var sourceData = StorageCacheUtils.getDataContainer(machine.getLocation());
            if (sourceData == null || sourceData.isPendingRemove()) {
                continue;
            }

            SlimefunItem source = SlimefunItem.getById(sourceData.getSfId());
            if (source == null || source instanceof OutputChest || source.isDisabledIn(machine.getWorld())
                    || (!(source instanceof EnhancedFurnace) && !BlockMenuPreset.isInventory(source.getId()))
                    || !protection.hasPermission(owner, machine, Interaction.INTERACT_BLOCK)) {
                continue;
            }

            if (source instanceof EnhancedFurnace
                    && PaperLib.getBlockState(machine, false).getState() instanceof Furnace furnace) {
                var inventory = furnace.getInventory();
                ItemStack result = inventory.getResult();
                if (result != null && !result.isEmpty()) {
                    inventory.setResult(insert(target, result));
                }
            } else if (!sourceData.isDataLoaded()) {
                StorageCacheUtils.requestLoad(sourceData);
            } else {
                DirtyChestMenu menu = switch (sourceData) {
                    case SlimefunBlockData local -> local.getBlockMenu();
                    case SlimefunUniversalBlockData universal -> universal.getMenu();
                    default -> null;
                };
                if (menu != null) {
                    collectMenuOutput(menu, target);
                }
            }
        }
    }

    private static void collectMenuOutput(DirtyChestMenu menu, Inventory target) {
        // Some machines write their output on the asynchronous Slimefun ticker.
        synchronized (menu) {
            if (menu.locked()) {
                return;
            }

            var preset = menu.getPreset();
            int[] outputSlots = preset.getSlotsAccessedByItemTransport(menu, ItemTransportFlow.WITHDRAW, null);
            int[] inputSlots = preset.getSlotsAccessedByItemTransport(ItemTransportFlow.INSERT);
            int size = menu.toInventory().getSize();

            for (int slot : outputSlots) {
                if (slot < 0 || slot >= size || preset.getPresetSlots().contains(slot)
                        || ArrayUtils.contains(inputSlots, slot)) {
                    continue;
                }

                ItemStack result = menu.getItemInSlot(slot);
                if (result == null || result.isEmpty() || ArrayUtils.contains(
                        preset.getSlotsAccessedByItemTransport(menu, ItemTransportFlow.INSERT, result), slot)) {
                    continue;
                }

                ItemStack remaining = insert(target, result);
                if (remaining == null || remaining.getAmount() != result.getAmount()) {
                    menu.replaceExistingItem(slot, remaining);
                }
            }
        }
    }

    private static @Nullable ItemStack insert(Inventory destination, ItemStack result) {
        return destination.addItem(result.clone()).get(0);
    }

    @Nonnull
    public static Optional<Inventory> findOutputChestFor(@Nonnull Block b, @Nonnull ItemStack item) {
        for (BlockFace face : possibleFaces) {
            Block potentialOutput = b.getRelative(face);

            // Check if the target block is a Chest
            if (potentialOutput.getType() == Material.CHEST) {
                SlimefunItem slimefunItem = StorageCacheUtils.getSlimefunItem(potentialOutput.getLocation());

                // Fixes #3012 - Check if the OutputChest is not disabled here.
                if (slimefunItem instanceof OutputChest && !slimefunItem.isDisabledIn(b.getWorld())) {
                    // Found the output chest! Now, let's check if we can fit the product in it.
                    BlockState state =
                            PaperLib.getBlockState(potentialOutput, false).getState();

                    if (state instanceof Chest chest) {
                        Inventory inv = chest.getInventory();

                        // Check if the Item fits into that inventory.
                        if (InvUtils.fits(inv, item)) {
                            return Optional.of(inv);
                        }
                    }
                }
            }
        }

        return Optional.empty();
    }

    @Override
    public boolean loadDataByDefault() {
        return true;
    }
}
