package io.github.thebusybiscuit.slimefun4.core.services.holograms;

import io.github.bakedlibs.dough.blocks.BlockPosition;
import io.github.thebusybiscuit.slimefun4.core.attributes.HologramOwner;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import it.sottosopra.holograms.api.HologramAPI;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.logging.Level;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.apache.commons.lang.Validate;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.ArmorStand;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Vector;

/**
 * Handles every hologram created by Slimefun through the SottoSopraHolograms API.
 *
 * <p>The previous implementation spawned persistent {@link ArmorStand ArmorStands}.
 * SottoSopraHolograms renders packet-only displays instead, so these indicators do
 * not create real entities in the world.
 *
 * @see HologramOwner
 */
public class HologramsService {

    private static final String ID_PREFIX = "slimefun_machine_";
    private static final double LEGACY_SCAN_RADIUS = 0.5;

    private final Plugin plugin;
    private final Vector defaultOffset = new Vector(0.5, 0.75, 0.5);

    public HologramsService(@Nonnull Plugin plugin) {
        this.plugin = plugin;
    }

    /** SottoSopraHolograms owns its lifecycle and viewer tasks. */
    public void start() {
        plugin.getLogger().info("Ologrammi Slimefun collegati alle API di SottoSopraHolograms.");
    }

    @Nonnull
    public Vector getDefaultOffset() {
        return defaultOffset;
    }

    private void updateHologram(
            @Nonnull Location loc, @Nonnull Consumer<it.sottosopra.holograms.Hologram> consumer) {
        Validate.notNull(loc, "Location must not be null");
        Validate.notNull(consumer, "Callbacks must not be null");

        Runnable runnable = () -> {
            try {
                it.sottosopra.holograms.Hologram hologram = getOrCreate(loc);
                if (hologram != null) {
                    consumer.accept(hologram);
                }
            } catch (Exception | LinkageError ex) {
                Slimefun.logger().log(Level.SEVERE, "Ologramma situato in {0}", new BlockPosition(loc));
                Slimefun.logger().log(Level.SEVERE, "Errore durante l'aggiornamento dell'ologramma", ex);
            }
        };

        if (Bukkit.isPrimaryThread()) {
            runnable.run();
        } else {
            Slimefun.runSync(runnable);
        }
    }

    @Nullable
    private it.sottosopra.holograms.Hologram getOrCreate(@Nonnull Location loc) {
        String id = id(loc);
        it.sottosopra.holograms.Hologram hologram = HologramAPI.get(id);
        if (hologram == null) {
            removeLegacyArmorStands(loc);
            hologram = HologramAPI.builder(id, loc)
                    .persistent(false)
                    .background("transparent")
                    .shadowed(true)
                    .seeThrough(true)
                    .lineWidth(300)
                    .viewRange(1.0)
                    .build();
        } else if (!sameLocation(hologram.getLocation(), loc)) {
            hologram.teleport(loc);
        }
        return hologram;
    }

    public boolean removeHologram(@Nonnull Location loc) {
        Validate.notNull(loc, "Location cannot be null");
        if (!Bukkit.isPrimaryThread()) {
            throw new UnsupportedOperationException("Non puoi rimuovere un ologramma in modo asincrono.");
        }

        try {
            removeLegacyArmorStands(loc);
            return HologramAPI.delete(id(loc));
        } catch (Exception | LinkageError ex) {
            Slimefun.logger().log(Level.SEVERE, "Ologramma situato in {0}", new BlockPosition(loc));
            Slimefun.logger().log(Level.SEVERE, "Errore durante la rimozione dell'ologramma", ex);
            return false;
        }
    }

    public void clearIslandHolograms(World world, int minX, int maxX, int minZ, int maxZ) {
        if (!Bukkit.getPluginManager().isPluginEnabled("SottoSopraHolograms")) {
            return;
        }
        String worldKey = world.getUID().toString().replace("-", "") + '_';
        List<String> prefixes = List.of(ID_PREFIX + worldKey,
                "slimefun_projector_" + worldKey, "fluffymachines_barrel_" + worldKey);
        for (String id : HologramAPI.getIds()) {
            for (String prefix : prefixes) {
                if (!id.startsWith(prefix)) {
                    continue;
                }
                String[] anchor = id.substring(prefix.length()).split("_", 3);
                if (anchor.length == 3) {
                    try {
                        int x = Integer.parseInt(anchor[0]);
                        int z = Integer.parseInt(anchor[2]);
                        if (x >= minX && x <= maxX && z >= minZ && z <= maxZ) {
                            HologramAPI.delete(id);
                        }
                    } catch (NumberFormatException ignored) {
                        // The ID does not have a coordinate suffix.
                    }
                }
                break;
            }
        }
    }

    public void setHologramLabel(@Nonnull Location loc, @Nullable String label) {
        Validate.notNull(loc, "Location must not be null");
        if (label == null) {
            Runnable remove = () -> removeHologram(loc);
            if (Bukkit.isPrimaryThread()) {
                remove.run();
            } else {
                Slimefun.runSync(remove);
            }
            return;
        }

        String apiText = toApiText(label);
        updateHologram(loc, hologram -> {
            List<String> lines = List.of(apiText);
            if (!hologram.getLines().equals(lines)) {
                hologram.setLines(lines);
            }
        });
    }

    private static String id(Location loc) {
        return ID_PREFIX
                + loc.getWorld().getUID().toString().replace("-", "")
                + '_'
                + loc.getBlockX()
                + '_'
                + loc.getBlockY()
                + '_'
                + loc.getBlockZ();
    }

    private static String toApiText(String text) {
        return text.replace('§', '&');
    }

    private static boolean sameLocation(Location first, Location second) {
        return first != null
                && first.getWorld() != null
                && second.getWorld() != null
                && Objects.equals(first.getWorld(), second.getWorld())
                && Math.abs(first.getX() - second.getX()) < 0.0001
                && Math.abs(first.getY() - second.getY()) < 0.0001
                && Math.abs(first.getZ() - second.getZ()) < 0.0001;
    }

    /** Removes ArmorStand holograms left by versions prior to this integration. */
    private static void removeLegacyArmorStands(Location loc) {
        if (loc.getWorld() == null) {
            return;
        }
        loc.getWorld()
                .getNearbyEntities(
                        loc,
                        LEGACY_SCAN_RADIUS,
                        LEGACY_SCAN_RADIUS,
                        LEGACY_SCAN_RADIUS,
                        entity -> entity instanceof ArmorStand armorStand
                                && !armorStand.isVisible()
                                && armorStand.isSilent()
                                && !armorStand.hasGravity())
                .forEach(org.bukkit.entity.Entity::remove);
    }
}
