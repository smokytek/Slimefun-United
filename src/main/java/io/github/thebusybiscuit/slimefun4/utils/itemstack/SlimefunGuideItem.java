package io.github.thebusybiscuit.slimefun4.utils.itemstack;

import io.github.bakedlibs.dough.common.ChatColors;
import io.github.bakedlibs.dough.data.persistent.PersistentDataAPI;
import io.github.thebusybiscuit.slimefun4.core.guide.SlimefunGuide;
import io.github.thebusybiscuit.slimefun4.core.guide.SlimefunGuideImplementation;
import io.github.thebusybiscuit.slimefun4.core.guide.SlimefunGuideMode;
import io.github.thebusybiscuit.slimefun4.core.services.ItalianTextFiles;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import java.util.List;
import javax.annotation.Nonnull;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

/**
 * This is just a helper {@link ItemStack} class for the {@link SlimefunGuide} {@link ItemStack}.
 *
 * @author TheBusyBiscuit
 *
 * @see SlimefunGuide
 * @see SlimefunGuideImplementation
 *
 */
public class SlimefunGuideItem extends ItemStack {

    public static final String CONFIG_PATH = "translations/it/slimefun/guide.yml";

    public SlimefunGuideItem(@Nonnull SlimefunGuideImplementation implementation, @Nonnull String name) {
        this(implementation, name, defaultLore(implementation.getMode()));
    }

    public static SlimefunGuideItem localized(SlimefunGuideImplementation implementation, String fallbackName) {
        return localized(implementation, fallbackName, ItalianTextFiles.load(Slimefun.instance(), CONFIG_PATH));
    }

    public static SlimefunGuideItem localized(
            SlimefunGuideImplementation implementation, String fallbackName, ConfigurationSection config) {
        String path = "guides." + implementation.getMode().name();
        String name = config.getString(path + ".name", fallbackName);
        List<String> lore = config.isList(path + ".lore")
                ? config.getStringList(path + ".lore")
                : defaultLore(implementation.getMode());
        return new SlimefunGuideItem(implementation, name, lore);
    }

    private SlimefunGuideItem(SlimefunGuideImplementation implementation, String name, List<String> lore) {
        super(Material.ENCHANTED_BOOK);

        ItemMeta meta = getItemMeta();
        meta.setDisplayName(ChatColors.color(name));
        meta.lore(lore.stream().map(ItalianTextFiles::legacyText).toList());

        PersistentDataAPI.setString(meta, Slimefun.getRegistry().getGuideDataKey(), implementation.getMode().name());
        Slimefun.getItemTextureService().setTexture(meta, "SLIMEFUN_GUIDE");

        setItemMeta(meta);
    }

    private static List<String> defaultLore(SlimefunGuideMode mode) {
        return List.of(
                mode == SlimefunGuideMode.CHEAT_MODE ? "&4&lSolo amministratori" : "",
                "&eClic destro &8\u21E8 &7Sfoglia gli oggetti",
                "&eShift + Clic destro &8\u21E8 &7Apri impostazioni / informazioni");
    }
}
