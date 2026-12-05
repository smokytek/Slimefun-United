package io.github.thebusybiscuit.slimefun4.implementation;

import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItemStack;
import io.github.thebusybiscuit.slimefun4.core.services.ItalianTextFiles;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

/** Applica a tutti gli oggetti Slimefun i file YAML italiani modificabili. */
final class ItalianItemTranslations {

    private static final String TRANSLATIONS_PATH = "translations/it/slimefun/";

    private static final String[] FILES = {
        "armor.yml",
        "basic-machines.yml",
        "cargo-management.yml",
        "energy-and-electricity.yml",
        "food.yml",
        "gps.yml",
        "magical-armor.yml",
        "magical-gadgets.yml",
        "magical-items.yml",
        "miscellaneous-items.yml",
        "programmable-androids.yml",
        "resources.yml",
        "secret-items.yml",
        "talismans-1.yml",
        "talismans-2.yml",
        "technical-components.yml",
        "technical-gadgets.yml",
        "tools.yml",
        "useful-items.yml",
        "weapons.yml"
    };

    private ItalianItemTranslations() {}

    static void applyTemplates(Slimefun plugin) {
        Map<String, Translation> translations = new HashMap<>();
        for (String file : FILES) load(plugin, file, translations);
        var lore = ItalianTextFiles.load(plugin, TRANSLATIONS_PATH + "lore-builder.yml").getConfigurationSection("lore");
        var templates = new ItalianLoreTemplates(lore == null ? new MemoryConfiguration() : lore);

        int applied = 0;
        for (Field field : SlimefunItems.class.getFields()) {
            if (!Modifier.isStatic(field.getModifiers())
                    || !SlimefunItemStack.class.isAssignableFrom(field.getType())) {
                continue;
            }

            try {
                SlimefunItemStack item = (SlimefunItemStack) field.get(null);
                Translation translation = item == null ? null : translations.get(item.getItemId());
                if (translation != null && translateItemStack(item, translation, templates)) applied++;
            } catch (IllegalAccessException ex) {
                plugin.getLogger().log(Level.WARNING, "Impossibile tradurre il modello " + field.getName(), ex);
            }
        }

        plugin.getLogger().info("Traduzione preventiva applicata a " + applied + " modelli Slimefun.");
    }

    private static void load(Slimefun plugin, String file, Map<String, Translation> translations) {
        var config = ItalianTextFiles.load(plugin, TRANSLATIONS_PATH + file);
        ConfigurationSection items = config.getConfigurationSection("translations");
        if (items == null) {
            return;
        }

        for (String id : items.getKeys(false)) {
            ConfigurationSection entry = items.getConfigurationSection(id);
            if (entry == null) {
                continue;
            }

            Map<Integer, String> overrides = new HashMap<>();
            ConfigurationSection lines = entry.getConfigurationSection("lore-overrides");
            if (lines != null) {
                for (String key : lines.getKeys(false)) {
                    try {
                        int line = Integer.parseInt(key);
                        if (line > 0 && lines.isString(key)) {
                            overrides.put(line, lines.getString(key));
                        }
                    } catch (NumberFormatException ex) {
                        plugin.getLogger().warning("Riga lore non valida per " + id + " in " + file + ": " + key);
                    }
                }
            }

            translations.put(id, new Translation(entry.getString("name"), entry.getStringList("lore"), overrides));
        }
    }

    private static boolean translateItemStack(ItemStack item, Translation translation, ItalianLoreTemplates templates) {
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return false;
        }

        if (translation.name() != null) {
            meta.displayName(ItalianTextFiles.legacyText(templates.resolve(translation.name())));
        }

        if (!translation.lore().isEmpty() || !translation.overrides().isEmpty()) {
            List<Component> lore = new ArrayList<>();
            if (translation.lore().isEmpty()) {
                List<Component> original = meta.lore();
                if (original != null) {
                    lore.addAll(original);
                }
            } else {
                for (String line : translation.lore()) {
                    lore.add(ItalianTextFiles.legacyText(templates.resolve(line)));
                }
            }

            // Override indices are one-based and include blank lines.
            translation.overrides().forEach((line, text) -> {
                if (line <= lore.size()) {
                    lore.set(line - 1, ItalianTextFiles.legacyText(templates.resolve(text)));
                }
            });
            if (!lore.isEmpty()) {
                meta.lore(lore);
            }
        }

        item.setItemMeta(meta);
        return true;
    }

    private record Translation(String name, List<String> lore, Map<Integer, String> overrides) {}
}
