package io.github.thebusybiscuit.slimefun4.core.commands.subcommands;

import io.github.thebusybiscuit.slimefun4.core.commands.SlimefunCommand;
import io.github.thebusybiscuit.slimefun4.core.commands.SubCommand;
import io.github.thebusybiscuit.slimefun4.core.guide.SlimefunGuideMode;
import io.github.thebusybiscuit.slimefun4.core.services.ItalianTextFiles;
import io.github.thebusybiscuit.slimefun4.core.services.LocalizationService;
import io.github.thebusybiscuit.slimefun4.core.services.localization.LanguageFile;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import io.github.thebusybiscuit.slimefun4.implementation.guide.SurvivalSlimefunGuide;
import io.github.thebusybiscuit.slimefun4.utils.itemstack.SlimefunGuideItem;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.logging.Level;
import javax.annotation.Nonnull;
import javax.annotation.ParametersAreNonnullByDefault;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;

/**
 * {@link ReloadCommand} is to handle reloading of slimefun configs
 *
 * @author StarWishsama
 */
public class ReloadCommand extends SubCommand {

    private static final String PERMISSION = "slimefun.command.reload";
    private static final String PLACED_MODELS = "config/placed-models.yml";
    private static final String TRANSLATIONS = "translations/it/slimefun/";
    private static final List<String> STARTUP_ONLY = List.of(
            "block-storage.yml", "profile-storage.yml", "item-models.yml", "resources.yml");

    @ParametersAreNonnullByDefault
    ReloadCommand(Slimefun plugin, SlimefunCommand cmd) {
        super(plugin, cmd, "reload", false);
    }

    @Nonnull
    @Override
    protected String getDescription() {
        return "commands.reload.description";
    }

    @Override
    public void onExecute(@Nonnull CommandSender sender, @Nonnull String[] args) {
        if (!canReload(sender)) {
            Slimefun.getLocalization().sendMessage(sender, "messages.no-permission", true);
            return;
        }

        if (args.length > 2) {
            send(sender, "usage", "");
            return;
        }

        boolean all = args.length == 1 || args[1].equalsIgnoreCase("all");
        var targets = targets(plugin, all);
        if (!all) {
            String requested = args[1].replace('\\', '/').toLowerCase(Locale.ROOT);
            if (requested.equals("placed-models") || requested.equals("placed-models.yml")) {
                requested = PLACED_MODELS;
            } else if (!requested.endsWith(".yml") && !requested.endsWith(".yaml")) {
                requested += ".yml";
            }

            for (var entry : targets.entrySet()) {
                if (requested.equalsIgnoreCase(entry.getKey())) {
                    if (reload(entry.getKey(), entry.getValue())) {
                        send(sender, "files-success", entry.getKey());
                    } else {
                        send(sender, "files-failed", entry.getKey());
                    }
                    return;
                }
            }
            if (STARTUP_ONLY.contains(requested) || requested.startsWith(TRANSLATIONS)) {
                send(sender, "restart-required", requested);
            } else {
                send(sender, "unknown-file", requested);
                send(sender, "available-files", String.join(", ", targets.keySet()));
            }
            return;
        }

        List<String> reloaded = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        for (var entry : targets.entrySet()) {
            (reload(entry.getKey(), entry.getValue()) ? reloaded : failed).add(entry.getKey());
        }
        if (!reloaded.isEmpty()) {
            send(sender, "files-success", String.join(", ", reloaded));
        }
        if (!failed.isEmpty()) {
            send(sender, "files-failed", String.join(", ", failed));
        }
    }

    public static List<String> getSuggestions(Slimefun plugin, CommandSender sender) {
        if (!canReload(sender)) return List.of();

        List<String> suggestions = new ArrayList<>(targets(plugin, true).keySet());
        suggestions.addFirst("all");
        return suggestions;
    }

    private static boolean canReload(CommandSender sender) {
        return sender.hasPermission(PERMISSION) || sender instanceof ConsoleCommandSender;
    }

    private static Map<String, BooleanSupplier> targets(Slimefun plugin, boolean all) {
        Map<String, BooleanSupplier> files = new LinkedHashMap<>();
        files.put("config.yml", () -> Slimefun.getConfigManager().reloadMain(!all));
        files.put("Items.yml", () -> Slimefun.getConfigManager().reloadItems());
        files.put("Researches.yml", () -> Slimefun.getConfigManager().reloadResearches());
        files.put("permissions.yml", () -> Slimefun.getPermissionsService().reload());
        files.put("sounds.yml", () -> Slimefun.getSoundService().reload());
        files.put("messages.yml", () -> Slimefun.getLocalization().reloadMessages());
        files.put("wiki.yml", plugin::reloadWiki);
        files.put("calculator.yml", plugin::reloadCalculator);
        files.put(PLACED_MODELS, () -> Slimefun.getPlacedModels().reload());
        files.put(LocalizationService.GUIDE_UI_PATH, () -> Slimefun.getLocalization().reloadGuideUi());
        files.put(SlimefunGuideItem.CONFIG_PATH, () -> reloadGuideBooks(plugin));
        var language = Slimefun.getLocalization().getDefaultLanguage();
        if (language != null) {
            for (LanguageFile file : LanguageFile.values()) {
                if (file != LanguageFile.MESSAGES) {
                    files.put(file.getFilePath(language).substring(1),
                            () -> Slimefun.getLocalization().reloadLanguageFile(file));
                }
            }
        }
        for (var world : Bukkit.getWorlds()) {
            files.put("world-settings/" + world.getName() + ".yml",
                    () -> Slimefun.getWorldSettingsService().reload(world));
        }
        return files;
    }

    private static boolean reloadGuideBooks(Slimefun plugin) {
        var config = ItalianTextFiles.reload(plugin, SlimefunGuideItem.CONFIG_PATH);
        if (config == null) return false;
        for (var mode : SlimefunGuideMode.values()) {
            if (Slimefun.getRegistry().getSlimefunGuide(mode) instanceof SurvivalSlimefunGuide guide) {
                guide.reloadGuideBook(config);
            }
        }
        return true;
    }

    private boolean reload(String file, BooleanSupplier action) {
        try {
            return action.getAsBoolean();
        } catch (RuntimeException | LinkageError ex) {
            plugin.getLogger().log(Level.WARNING, "Impossibile ricaricare " + file, ex);
            return false;
        }
    }

    private void send(CommandSender sender, String key, String files) {
        Slimefun.getLocalization().sendMessage(sender, "commands.reload." + key, true,
                message -> message.replace("{files}", files));
    }
}
