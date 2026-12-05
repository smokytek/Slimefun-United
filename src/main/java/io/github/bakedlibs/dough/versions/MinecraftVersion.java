package io.github.bakedlibs.dough.versions;

import io.github.bakedlibs.dough.common.CommonPatterns;
import javax.annotation.Nonnull;
import org.apache.commons.lang3.Validate;
import org.bukkit.Bukkit;
import org.bukkit.Server;

/**
 * Minecraft version parser with support for the 26.x version scheme.
 */
public class MinecraftVersion extends SemanticVersion {

    public MinecraftVersion(int major, int minor, int patch) {
        super(major, minor, patch);
    }

    private MinecraftVersion(@Nonnull SemanticVersion version) {
        this(version.getMajorVersion(), version.getMinorVersion(), version.getPatchVersion());
    }

    public static @Nonnull MinecraftVersion of(@Nonnull Server server) throws UnknownServerVersionException {
        Validate.notNull(server, "Server should not be null!");

        // Paper 26.x exposes build metadata in getBukkitVersion(), while this
        // method always returns the clean Minecraft version (for example 26.2).
        try {
            return new MinecraftVersion(SemanticVersion.parse(server.getMinecraftVersion()));
        } catch (Exception ignored) {
            // Keep the legacy fallback for older Bukkit-compatible servers.
        }

        String bukkitVersion = server.getBukkitVersion();
        try {
            String minecraftVersion = CommonPatterns.DASH.split(bukkitVersion)[0];
            return new MinecraftVersion(SemanticVersion.parse(minecraftVersion));
        } catch (Exception x) {
            throw new UnknownServerVersionException(bukkitVersion, x);
        }
    }

    public static @Nonnull MinecraftVersion get() throws UnknownServerVersionException {
        return of(Bukkit.getServer());
    }

    public static boolean isMocked(@Nonnull Server server) {
        Class<?> clazz = server.getClass();
        while (clazz != null) {
            if (clazz.getName().endsWith("mockbukkit.ServerMock")) {
                return true;
            }
            clazz = clazz.getSuperclass();
        }
        return false;
    }

    public static boolean isMocked() {
        return isMocked(Bukkit.getServer());
    }

    @Override
    public @Nonnull String getAsString() {
        return "Minecraft " + super.getAsString();
    }
}
