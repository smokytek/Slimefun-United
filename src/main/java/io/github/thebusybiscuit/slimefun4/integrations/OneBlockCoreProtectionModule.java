package io.github.thebusybiscuit.slimefun4.integrations;

import io.github.bakedlibs.dough.protection.Interaction;
import io.github.bakedlibs.dough.protection.ProtectionModule;
import java.lang.reflect.Method;
import java.util.Optional;
import java.util.UUID;
import javax.annotation.Nonnull;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/**
 * Makes every Slimefun protection check respect OneBlockCore island access.
 * Reflection keeps OneBlockCore optional and avoids linking Slimefun to one
 * specific OneBlockCore build.
 */
final class OneBlockCoreProtectionModule implements ProtectionModule {

    private final Plugin oneBlockCore;
    private Method islandsMethod;
    private Method teamsMethod;
    private Method nearestOwnerMethod;
    private Method isInsideIslandMethod;
    private Method hasAccessMethod;
    private Method canInteractMethod;
    private Method ownerUuidMethod;

    OneBlockCoreProtectionModule(@Nonnull Plugin oneBlockCore) {
        this.oneBlockCore = oneBlockCore;
    }

    @Override
    public void load() {
        try {
            islandsMethod = oneBlockCore.getClass().getMethod("islands");
            teamsMethod = oneBlockCore.getClass().getMethod("teams");

            Object islands = islandsMethod.invoke(oneBlockCore);
            Object teams = teamsMethod.invoke(oneBlockCore);
            nearestOwnerMethod = islands.getClass().getMethod("nearestOwner", Location.class);
            isInsideIslandMethod = findMethod(islands.getClass(), "isInsideIsland", 2);
            hasAccessMethod = teams.getClass().getMethod("hasAccess", UUID.class, UUID.class);
            canInteractMethod = findMethod(teams.getClass(), "canInteract", 2);
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException("API di protezione OneBlockCore non compatibile", ex);
        }
    }

    @Override
    public @Nonnull Plugin getPlugin() {
        return oneBlockCore;
    }

    @Override
    public boolean hasPermission(
            @Nonnull OfflinePlayer offlinePlayer, @Nonnull Location location, @Nonnull Interaction interaction) {
        try {
            Object islands = islandsMethod.invoke(oneBlockCore);
            Optional<?> nearestOwner = (Optional<?>) nearestOwnerMethod.invoke(islands, location);

            // Locations outside an island are not managed by OneBlockCore.
            if (nearestOwner.isEmpty()) {
                return true;
            }

            Object island = nearestOwner.get();
            if (!(boolean) isInsideIslandMethod.invoke(islands, island, location)) {
                return true;
            }

            Object teams = teamsMethod.invoke(oneBlockCore);
            Player onlinePlayer = offlinePlayer.getPlayer();
            if (onlinePlayer != null) {
                return (boolean) canInteractMethod.invoke(teams, onlinePlayer, island);
            }

            if (ownerUuidMethod == null) {
                ownerUuidMethod = island.getClass().getMethod("uuid");
            }
            UUID owner = (UUID) ownerUuidMethod.invoke(island);
            return (boolean) hasAccessMethod.invoke(teams, offlinePlayer.getUniqueId(), owner);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            // Fail closed: an integration failure must never grant access to an island.
            oneBlockCore.getLogger().warning("Controllo protezione Slimefun/OneBlockCore fallito: " + ex.getMessage());
            return false;
        }
    }

    private static Method findMethod(Class<?> type, String name, int parameterCount) throws NoSuchMethodException {
        for (Method method : type.getMethods()) {
            if (method.getName().equals(name) && method.getParameterCount() == parameterCount) {
                return method;
            }
        }
        throw new NoSuchMethodException(type.getName() + '#' + name);
    }
}
