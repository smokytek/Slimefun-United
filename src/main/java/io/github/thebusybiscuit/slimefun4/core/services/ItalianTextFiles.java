package io.github.thebusybiscuit.slimefun4.core.services;

import io.github.bakedlibs.dough.common.ChatColors;
import io.github.thebusybiscuit.slimefun4.core.config.ReloadableYaml;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

public final class ItalianTextFiles {

    private ItalianTextFiles() {}

    public static YamlConfiguration load(Slimefun plugin, String relativePath) {
        File file = new File(plugin.getDataFolder(), relativePath);
        if (!file.isFile() && !plugin.isUnitTest()) {
            plugin.saveResource(relativePath, false);
        }

        var config = createConfiguration();
        if (file.isFile()) {
            try {
                config.load(file);
            } catch (IOException | InvalidConfigurationException ex) {
                plugin.getLogger().log(Level.WARNING, "Impossibile leggere " + file, ex);
            }
        }

        addDefaults(plugin, relativePath, config);
        return config;
    }

    public static YamlConfiguration reload(Slimefun plugin, String relativePath) {
        var config = createConfiguration();
        if (!ReloadableYaml.loadResource(plugin, relativePath, config)) return null;
        addDefaults(plugin, relativePath, config);
        return config;
    }

    private static YamlConfiguration createConfiguration() {
        var config = new YamlConfiguration();
        config.options().parseComments(false).copyDefaults(true);
        return config;
    }

    private static void addDefaults(Slimefun plugin, String relativePath, YamlConfiguration config) {
        try (var bundled = plugin.getResource(relativePath)) {
            if (bundled != null) {
                config.setDefaults(YamlConfiguration.loadConfiguration(
                        new InputStreamReader(bundled, StandardCharsets.UTF_8)));
            }
        } catch (IOException ex) {
            plugin.getLogger().log(Level.WARNING, "Impossibile leggere il testo predefinito " + relativePath, ex);
        }
    }

    public static Component legacyText(String text) {
        return LegacyComponentSerializer.legacySection().deserialize(ChatColors.color(text))
                .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }
}
