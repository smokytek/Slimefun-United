package io.github.thebusybiscuit.slimefun4.integrations;

import com.xzavier0722.mc.plugin.slimefun4.storage.controller.attributes.UniversalBlock;
import dev.lone.itemsadder.api.CustomBlock;
import dev.lone.itemsadder.api.CustomFurniture;
import dev.lone.itemsadder.api.CustomStack;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun4.core.attributes.NotPlaceable;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import io.github.thebusybiscuit.slimefun4.implementation.items.electric.generators.LavaGenerator;
import io.github.thebusybiscuit.slimefun4.implementation.items.electric.generators.SolarGenerator;
import io.github.thebusybiscuit.slimefun4.implementation.items.electric.machines.ElectricFurnace;
import io.github.thebusybiscuit.slimefun4.implementation.items.electric.machines.ElectricIngotPulverizer;
import io.github.thebusybiscuit.slimefun4.implementation.items.electric.machines.ElectricOreGrinder;
import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;
import javax.annotation.Nullable;
import me.mrCookieSlime.Slimefun.api.inventory.BlockMenuPreset;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.BlockFace;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

/** Resolves the server's registered ItemsAdder models separately from Slimefun's machine state. */
public final class PlacedModelRegistry {

    private static final String CONFIG_FILE = "config/placed-models.yml";
    private static final List<BlockFace> FACINGS = List.of(BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST);

    private final Slimefun plugin;
    private Map<String, ModelOverride> overrides = Map.of();
    private Set<String> realNote = Set.of();
    private Set<String> blocks = Set.of();
    private Set<String> furniture = Set.of();
    private Set<String> items = Set.of();
    private final Set<String> missingItemModels = new HashSet<>();

    public PlacedModelRegistry(Slimefun plugin) {
        this.plugin = plugin;
    }

    public boolean loadConfiguration() {
        var file = new File(plugin.getDataFolder(), CONFIG_FILE);
        var yaml = new YamlConfiguration();
        yaml.options().parseComments(false);
        try {
            if (!file.isFile()) {
                if (plugin.isUnitTest()) {
                    return true;
                }
                plugin.saveResource(CONFIG_FILE, false);
            }
            yaml.load(file);
        } catch (IOException | InvalidConfigurationException | IllegalArgumentException ex) {
            plugin.getLogger().log(Level.WARNING, "Impossibile leggere " + CONFIG_FILE, ex);
            return false;
        }

        var entries = yaml.getConfigurationSection("overrides");
        Map<String, ModelOverride> loaded = new HashMap<>();
        if (entries != null) {
            for (String key : entries.getKeys(false)) {
                var entry = entries.getConfigurationSection(key);
                if (entry == null) {
                    plugin.getLogger().warning("Configurazione modello non valida per " + key + " in " + CONFIG_FILE);
                    continue;
                }

                String id = entry.getString("itemsadder-id", "").trim();
                String mode = entry.getString("mode", "auto").trim().toLowerCase(Locale.ROOT);
                if ((!id.isEmpty() && (!id.contains(":") || NamespacedKey.fromString(id) == null))
                        || !List.of("auto", "real-note", "overlay", "vanilla").contains(mode)) {
                    plugin.getLogger().warning("ID ItemsAdder o modalità non validi per " + key + " in " + CONFIG_FILE);
                    continue;
                }
                loaded.put(key.toUpperCase(Locale.ROOT), new ModelOverride(id, mode));
            }
        }
        overrides = Map.copyOf(loaded);
        return true;
    }

    public boolean reload() {
        if (!loadConfiguration()) return false;
        refresh();
        return true;
    }

    public void refresh() {
        realNote = Set.of();
        blocks = Set.of();
        furniture = Set.of();
        items = Set.of();
        missingItemModels.clear();
        if (!Bukkit.getPluginManager().isPluginEnabled("ItemsAdder")) {
            return;
        }

        try {
            Set<String> registeredBlocks = Set.copyOf(CustomBlock.getNamespacedIdsInRegistry());
            Set<String> noteBlocks = new HashSet<>();
            for (String id : registeredBlocks) {
                try {
                    // The static lookup reads block data without constructing an ItemsAdder item wrapper.
                    var data = CustomBlock.getBaseBlockData(id);
                    if (data != null && data.getMaterial() == Material.NOTE_BLOCK) {
                        noteBlocks.add(id);
                    }
                } catch (RuntimeException ex) {
                    plugin.getLogger().log(Level.FINE, "Blocco ItemsAdder incompleto per " + id, ex);
                }
            }
            furniture = Set.copyOf(CustomFurniture.getNamespacedIdsInRegistry());
            items = Set.copyOf(CustomStack.getNamespacedIdsInRegistry());
            blocks = registeredBlocks;
            realNote = Set.copyOf(noteBlocks);
        } catch (RuntimeException | LinkageError ex) {
            plugin.getLogger().log(Level.WARNING, "Impossibile leggere il registro dei modelli di ItemsAdder", ex);
        }
    }

    public Selection resolve(SlimefunItem item, Material vanilla) {
        String key = item.getId().toUpperCase(Locale.ROOT);
        ModelOverride override = overrides.get(key);
        boolean explicitId = override != null && !override.id().isEmpty();
        String id = explicitId ? override.id() : "slimefun:" + key.toLowerCase(Locale.ROOT);
        if (!vanilla.isBlock() || item instanceof NotPlaceable) {
            return new Selection(id, Mode.VANILLA, "oggetto non piazzabile");
        }
        boolean itemModel = items.contains(id);
        boolean legacyModel = Slimefun.getItemTextureService().isActive()
                && Slimefun.getItemTextureService().getModelData(item.getId()) != 0;
        if (override != null && override.mode().equals("vanilla")) {
            return new Selection(id, Mode.VANILLA, "disattivato da configurazione");
        }
        if (override != null && override.mode().equals("overlay")) {
            return itemModel || legacyModel
                    ? new Selection(id, Mode.OVERLAY, "conserva il blocco originale")
                    : new Selection(id, Mode.VANILLA, "modello dell'oggetto assente");
        }

        boolean tile = Slimefun.getBlockDataService().isTileEntity(vanilla);
        boolean solar = vanilla == Material.DAYLIGHT_DETECTOR && item instanceof SolarGenerator;
        Material originalMaterial = item instanceof LavaGenerator ? Material.PLAYER_HEAD : Material.FURNACE;
        boolean configuredRealNote = override != null && override.mode().equals("real-note");
        boolean canUseRealNote = vanilla == originalMaterial && supportsRealNote(item);
        if (configuredRealNote) {
            if (vanilla == Material.NOTE_BLOCK || item instanceof UniversalBlock
                    || item.useVanillaBlockBreaking() || !BlockMenuPreset.isInventory(item.getId())) {
                return new Selection(id, Mode.VANILLA, "REAL_NOTE da YAML richiede una macchina a blocco singolo con menu Slimefun");
            }
            canUseRealNote = true;
        }
        if (hasNoteBlock(id)) {
            if (canUseRealNote) {
                return new Selection(id, Mode.REAL_NOTE, "blocco ItemsAdder");
            }
            return new Selection(id, Mode.VANILLA, "famiglia da verificare per REAL_NOTE. È disponibile la modalità overlay");
        }
        if (!explicitId && canUseRealNote && hasNoteBlock(id + "_placed")) {
            return new Selection(id + "_placed", Mode.REAL_NOTE, "blocco ItemsAdder rilevato automaticamente");
        }
        if (configuredRealNote) {
            String expected = explicitId ? id : id + "_placed";
            return new Selection(expected, Mode.VANILLA, "atteso un modello REAL_NOTE nel registro ItemsAdder");
        }
        if ((!tile || solar) && furniture.contains(id)) {
            return new Selection(id, Mode.FURNITURE, "furniture solido ItemsAdder");
        }
        if (blocks.contains(id) || furniture.contains(id)) {
            return new Selection(id, Mode.VANILLA, "tipo di modello piazzato non supportato per questa macchina");
        }
        if (!tile && !solar && (itemModel || legacyModel)) {
            return new Selection(id, Mode.ITEM_DISPLAY, "modello dell'oggetto su supporto invisibile");
        }
        if (!explicitId && canUseRealNote && (itemModel || legacyModel)) {
            return new Selection(id, Mode.VANILLA, "trovato solo il modello dell'oggetto. Atteso REAL_NOTE " + id + "_placed");
        }
        return new Selection(id, Mode.VANILLA, itemModel || legacyModel
                ? "trovato solo il modello dell'oggetto" : "nessun modello piazzato registrato");
    }

    public boolean supportsRealNote(@Nullable SlimefunItem item) {
        return item instanceof ElectricFurnace || item instanceof ElectricOreGrinder
                || item instanceof ElectricIngotPulverizer || item instanceof LavaGenerator;
    }

    public boolean hasPlacedModel(String id) {
        return blocks.contains(id) || furniture.contains(id) || hasNoteBlock(id);
    }

    private boolean hasNoteBlock(String id) {
        return realNote.contains(id) || FACINGS.stream().anyMatch(face -> realNote.contains(directionalId(id, face)));
    }

    @Nullable public String noteVariant(String base, BlockFace facing) {
        String directional = directionalId(base, facing);
        if (realNote.contains(directional)) {
            return directional;
        }
        return realNote.contains(base) ? base : null;
    }

    private static String directionalId(String base, BlockFace facing) {
        return base + "_" + facing.name().toLowerCase(Locale.ROOT);
    }

    @Nullable public ItemStack itemModel(String id) {
        if (!items.contains(id) || missingItemModels.contains(id)
                || !Bukkit.getPluginManager().isPluginEnabled("ItemsAdder")) {
            return null;
        }
        try {
            CustomStack stack = CustomStack.getInstance(id);
            ItemStack item = stack == null ? null : stack.getItemStack();
            if (item != null && !item.isEmpty()) {
                return item.asOne();
            }
        } catch (RuntimeException | LinkageError ex) {
            plugin.getLogger().log(Level.FINE, "Modello dell'oggetto ItemsAdder non disponibile per " + id, ex);
        }
        missingItemModels.add(id);
        return null;
    }

    public enum Mode {
        REAL_NOTE,
        FURNITURE,
        ITEM_DISPLAY,
        OVERLAY,
        VANILLA
    }

    public record Selection(String id, Mode mode, String detail) {}

    private record ModelOverride(String id, String mode) {}
}
