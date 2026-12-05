package io.github.thebusybiscuit.slimefun4.implementation.items.androids;

import dev.lone.itemsadder.api.CustomStack;
import dev.lone.itemsadder.api.Events.ItemsAdderLoadDataEvent;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Tracks the cosmetic display independently from the android's block and saved data. */
public final class AndroidVisuals implements Listener {

    private static final String DEFAULT_ITEM = "cosmetici:orbit_helmet_orbit_water";
    private static final float SCALE = 0.58F;

    private final Slimefun plugin;
    private final NamespacedKey androidKey;
    private final Map<String, ItemDisplay> displays = new HashMap<>();
    private ItemStack model;

    public AndroidVisuals(Slimefun plugin) {
        this.plugin = plugin;
        androidKey = new NamespacedKey(plugin, "android-visual");
    }

    public void register() {
        var manager = Bukkit.getPluginManager();
        if (manager.getPlugin("ItemsAdder") == null) {
            return;
        }

        try {
            manager.registerEvents(new ItemsAdderListener(), plugin);
            manager.registerEvents(this, plugin);
            Bukkit.getScheduler().runTask(plugin, this::refresh);
        } catch (LinkageError error) {
            plugin.getLogger().log(Level.WARNING, "Unable to load the ItemsAdder android visual integration", error);
        }
    }

    private void refresh() {
        String id = Objects.requireNonNullElse(Slimefun.getCfg().getString("options.android-visual-item"), DEFAULT_ITEM);
        model = null;
        if (!id.isBlank() && Bukkit.getPluginManager().isPluginEnabled("ItemsAdder")) {
            try {
                CustomStack customItem = CustomStack.getInstance(id.trim());
                if (customItem != null && !customItem.getItemStack().isEmpty()) {
                    model = customItem.getItemStack().asOne();
                }
            } catch (RuntimeException | LinkageError error) {
                plugin.getLogger().log(Level.WARNING, "Unable to resolve the android visual item " + id, error);
            }
        }

        if (model == null) {
            clear();
        } else {
            for (ItemDisplay display : displays.values()) {
                display.setItemStack(model);
            }
        }
    }

    public void update(UUID android, Block block, String facing) {
        if (model == null) {
            return;
        }

        String key = android.toString();
        float yaw = switch (Objects.requireNonNullElse(facing, "NORTH")) {
            case "EAST" -> 90F;
            case "SOUTH" -> 180F;
            case "WEST" -> -90F;
            default -> 0F;
        };
        ItemDisplay display = displays.get(key);
        Location anchor = block.getLocation().add(0.5, SCALE / 2, 0.5);
        anchor.setYaw(yaw);

        if (display != null && display.isValid()) {
            Location current = display.getLocation();
            if (current.getWorld() == anchor.getWorld()
                    && current.getX() == anchor.getX() && current.getY() == anchor.getY()
                    && current.getZ() == anchor.getZ()) {
                if (current.getYaw() != yaw) {
                    display.setRotation(yaw, 0F);
                }
                return;
            }
            if (display.teleport(anchor)) {
                return;
            }
            display.remove();
        }

        displays.put(key, block.getWorld().spawn(anchor, ItemDisplay.class, entity -> {
            entity.setItemStack(model);
            entity.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
            entity.setTransformation(new Transformation(
                    new Vector3f(), new Quaternionf(), new Vector3f(SCALE), new Quaternionf()));
            entity.setGravity(false);
            entity.setInvulnerable(true);
            entity.setPersistent(false);
            entity.getPersistentDataContainer().set(androidKey, PersistentDataType.STRING, key);
        }));
    }

    public void remove(UUID android) {
        ItemDisplay display = displays.remove(android.toString());
        if (display != null) {
            display.remove();
        }
    }

    public void clear() {
        for (ItemDisplay display : List.copyOf(displays.values())) {
            display.remove();
        }
        displays.clear();
    }

    @EventHandler
    public void onEntityRemove(EntityRemoveEvent event) {
        if (event.getEntity() instanceof ItemDisplay display) {
            String key = display.getPersistentDataContainer().get(androidKey, PersistentDataType.STRING);
            if (key != null) {
                displays.remove(key, display);
            }
        }
    }

    private final class ItemsAdderListener implements Listener {
        @EventHandler
        public void onItemsAdderLoad(ItemsAdderLoadDataEvent event) {
            Bukkit.getScheduler().runTask(plugin, AndroidVisuals.this::refresh);
        }
    }
}
