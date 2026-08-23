package io.github.thebusybiscuit.slimefun4.implementation;

import io.github.bakedlibs.dough.common.ChatColors;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItemStack;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

/** Applica a tutti gli oggetti Slimefun i file YAML italiani modificabili. */
final class ItalianItemTranslations {

    private static final Field ITEM_STACK_TEMPLATE = itemStackTemplateField();

    private static final String[] FILES = {
        "armor.yml",
        "basic-machines.yml",
        "cargo-management.yml",
        "energy-and-electricity.yml",
        "food.yml",
        "gps.yml",
        "guide.yml",
        "lore-builder.yml",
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
        "ui.yml",
        "useful-items.yml",
        "weapons.yml"
    };

    private ItalianItemTranslations() {}

    static void applyTemplates(Slimefun plugin) {
        Map<String, Translation> translations = new HashMap<>();
        for (String file : FILES) load(plugin, file, translations);

        int applied = 0;
        for (Field field : SlimefunItems.class.getFields()) {
            if (!Modifier.isStatic(field.getModifiers())
                    || !SlimefunItemStack.class.isAssignableFrom(field.getType())) {
                continue;
            }

            try {
                SlimefunItemStack item = (SlimefunItemStack) field.get(null);
                Translation translation = item == null ? null : translations.get(item.getItemId());
                if (translation != null && translateItemStack(item, translation)) applied++;
            } catch (IllegalAccessException ex) {
                plugin.getLogger().log(Level.WARNING, "Impossibile tradurre il modello " + field.getName(), ex);
            }
        }

        plugin.getLogger().info("Traduzione preventiva applicata a " + applied + " modelli Slimefun.");
    }

    static void apply(Slimefun plugin) {
        Map<String, Translation> translations = new HashMap<>();
        for (String file : FILES) load(plugin, file, translations);

        int applied = 0;
        for (Map.Entry<String, Translation> entry : translations.entrySet()) {
            SlimefunItem sfItem = SlimefunItem.getById(entry.getKey());
            if (sfItem != null && translate(sfItem, entry.getValue())) applied++;
        }
        plugin.getLogger().info("Traduzione italiana configurabile: " + applied + " oggetti Slimefun tradotti.");
    }

    private static void load(Slimefun plugin, String file, Map<String, Translation> translations) {
        String resourcePath = "translations/it/slimefun/" + file;
        File externalFile = new File(plugin.getDataFolder(), resourcePath);
        if (!externalFile.exists()) {
            plugin.saveResource(resourcePath, false);
        }

        try (InputStream stream = new FileInputStream(externalFile)) {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                Translation translation = null;
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.matches("  [A-Z0-9_]+:")) {
                        translation = new Translation();
                        translations.put(line.substring(2, line.length() - 1), translation);
                    } else if (translation != null && line.startsWith("    name: ")) {
                        translation.name = scalar(line.substring(10));
                    } else if (translation != null && line.startsWith("    - ")) {
                        translation.lore.add(scalar(line.substring(6)));
                    }
                }
            }
        } catch (IOException ex) {
            plugin.getLogger().log(Level.SEVERE, "Impossibile leggere la traduzione configurabile " + externalFile, ex);
        }
    }

    private static String scalar(String value) {
        if (value.length() >= 2 && value.startsWith("'") && value.endsWith("'"))
            return value.substring(1, value.length() - 1).replace("''", "'");
        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\""))
            return value.substring(1, value.length() - 1);
        return value;
    }

    private static boolean translate(SlimefunItem slimefunItem, Translation translation) {
        if (translation.name == null) return false;
        ItemStack item;
        try {
            item = (ItemStack) ITEM_STACK_TEMPLATE.get(slimefunItem);
        } catch (IllegalAccessException ex) {
            return false;
        }
        return translateItemStack(item, translation);
    }

    private static boolean translateItemStack(ItemStack item, Translation translation) {
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return false;
        meta.setDisplayName(ChatColors.color(translation.name));
        if (!translation.lore.isEmpty()) {
            List<String> lore = new ArrayList<>();
            for (String line : translation.lore) lore.add(ChatColors.color(line));
            meta.setLore(lore);
        }
        item.setItemMeta(meta);
        return true;
    }

    private static Field itemStackTemplateField() {
        try {
            Field field = SlimefunItem.class.getDeclaredField("itemStackTemplate");
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }

    private static final class Translation {
        private String name;
        private final List<String> lore = new ArrayList<>();
    }
}
