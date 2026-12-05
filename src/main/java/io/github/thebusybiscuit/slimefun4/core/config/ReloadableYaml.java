package io.github.thebusybiscuit.slimefun4.core.config;

import io.github.bakedlibs.dough.config.Config;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.logging.Level;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

public final class ReloadableYaml {

    private ReloadableYaml() {}

    public static boolean reload(JavaPlugin plugin, Config config) {
        var target = config.getConfiguration();
        var candidate = new YamlConfiguration();
        if (target instanceof YamlConfiguration yaml) {
            candidate.options().parseComments(yaml.options().parseComments());
            candidate.options().codePointLimit(yaml.options().codePointLimit());
        }
        if (!load(plugin, config.getFile(), candidate)) return false;

        for (String key : new ArrayList<>(target.getKeys(false))) {
            target.set(key, null);
        }
        copySection(candidate, target);
        target.options().setHeader(candidate.options().getHeader()).setFooter(candidate.options().getFooter());
        return true;
    }

    private static void copySection(ConfigurationSection source, ConfigurationSection target) {
        for (var entry : source.getValues(false).entrySet()) {
            String key = entry.getKey();
            if (entry.getValue() instanceof ConfigurationSection child) {
                copySection(child, target.createSection(key));
            } else {
                target.set(key, entry.getValue());
            }
            target.setComments(key, source.getComments(key));
            target.setInlineComments(key, source.getInlineComments(key));
        }
    }

    public static boolean loadResource(JavaPlugin plugin, String path, YamlConfiguration config) {
        File file = new File(plugin.getDataFolder(), path);
        if (!file.exists()) {
            plugin.saveResource(path, false);
        }
        return load(plugin, file, config);
    }

    public static boolean load(JavaPlugin plugin, File file, FileConfiguration config) {
        try {
            config.load(file);
            return true;
        } catch (IOException | InvalidConfigurationException | RuntimeException ex) {
            plugin.getLogger().log(Level.WARNING, "Impossibile rileggere " + file, ex);
            return false;
        }
    }
}
