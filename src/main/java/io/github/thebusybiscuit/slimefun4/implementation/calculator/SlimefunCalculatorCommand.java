package io.github.thebusybiscuit.slimefun4.implementation.calculator;

import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun4.core.config.ReloadableYaml;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nonnull;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

/** Recursively reduces a registered Slimefun recipe to its base ingredients. */
public final class SlimefunCalculatorCommand implements CommandExecutor, TabCompleter {

    private static final MiniMessage MINI_MESSAGE = MiniMessage.miniMessage();
    private static final NumberFormat INTEGER = NumberFormat.getIntegerInstance(Locale.ITALY);
    private static final int MAX_SUGGESTIONS = 80;

    private final Slimefun plugin;
    private YamlConfiguration config = new YamlConfiguration();

    public SlimefunCalculatorCommand(@Nonnull Slimefun plugin) {
        this.plugin = plugin;
        reloadConfiguration();
    }

    public void register() {
        PluginCommand command = plugin.getCommand("slimefuncalculator");
        if (command == null) {
            plugin.getLogger().severe("Impossibile registrare /sfc: comando assente da plugin.yml");
            return;
        }
        command.setExecutor(this);
        command.setTabCompleter(this);
    }

    public boolean reloadConfiguration() {
        var loaded = new YamlConfiguration();
        if (!ReloadableYaml.loadResource(plugin, "calculator.yml", loaded)) return false;
        config = loaded;
        return true;
    }

    @Override
    public boolean onCommand(
            @Nonnull CommandSender sender,
            @Nonnull Command command,
            @Nonnull String label,
            @Nonnull String[] args) {
        if (!sender.hasPermission("slimefun.command.calculator")) {
            send(sender, message("no-permission", "<red>Non hai il permesso di utilizzare questo comando.</red>"));
            return true;
        }
        if (!config.getBoolean("enabled", true)) {
            send(sender, message("disabled", "<red>Il calcolatore Slimefun è disabilitato.</red>"));
            return true;
        }
        if (args.length < 2 || !args[0].equalsIgnoreCase("calc")) {
            send(sender, message("usage", "<yellow>Utilizzo:</yellow> <white>/sfc calc &lt;item&gt;</white>"));
            return true;
        }

        String query = String.join(" ", Arrays.copyOfRange(args, 1, args.length)).trim();
        SlimefunItem target = findItem(query);
        if (target == null) {
            send(sender, replace(message("unknown-item", "<red>Oggetto non trovato:</red> <white>{query}</white>"), "query", query));
            return true;
        }

        Calculation calculation = calculate(target);
        sendCalculation(sender, target, calculation);
        return true;
    }

    private Calculation calculate(SlimefunItem target) {
        Map<IngredientKey, Long> totals = new LinkedHashMap<>();
        Set<String> warnings = new LinkedHashSet<>();
        int maxDepth = Math.max(1, config.getInt("max-recursion-depth", 64));
        expand(target, 1L, 0, maxDepth, new LinkedHashSet<>(), totals, warnings);
        List<IngredientTotal> ingredients = totals.entrySet().stream()
                .map(entry -> new IngredientTotal(entry.getKey(), entry.getValue()))
                .sorted(Comparator.comparingLong(IngredientTotal::amount)
                        .reversed()
                        .thenComparing(value -> value.key().name(), String.CASE_INSENSITIVE_ORDER))
                .toList();
        return new Calculation(ingredients, List.copyOf(warnings));
    }

    private void expand(
            SlimefunItem item,
            long required,
            int depth,
            int maxDepth,
            Set<String> path,
            Map<IngredientKey, Long> totals,
            Set<String> warnings) {
        if (depth >= maxDepth) {
            addSlimefunLeaf(totals, item, required);
            warnings.add(replace(message("depth-warning", "Profondità massima raggiunta per {item}."), "item", plainName(item)));
            return;
        }
        if (!path.add(item.getId())) {
            addSlimefunLeaf(totals, item, required);
            warnings.add(replace(message("cycle-warning", "Ricetta ciclica rilevata per {item}."), "item", plainName(item)));
            return;
        }

        ItemStack[] recipe = item.getRecipe();
        if (isBaseResource(item, recipe)) {
            path.remove(item.getId());
            addSlimefunLeaf(totals, item, required);
            return;
        }

        int output = Math.max(1, item.getRecipeOutput().getAmount());
        long crafts = ceilDiv(required, output);
        for (ItemStack ingredient : recipe) {
            if (ingredient == null || ingredient.getType().isAir() || ingredient.getAmount() <= 0) continue;
            long amount = multiply(crafts, ingredient.getAmount());
            SlimefunItem nested = SlimefunItem.getByItem(ingredient);
            if (nested == null) addVanillaLeaf(totals, ingredient, amount);
            else expand(nested, amount, depth + 1, maxDepth, path, totals, warnings);
        }
        path.remove(item.getId());
    }

    private boolean isBaseResource(SlimefunItem item, ItemStack[] recipe) {
        if (recipe == null || Arrays.stream(recipe).noneMatch(stack -> stack != null && !stack.getType().isAir())) return true;
        String type = item.getRecipeType().getKey().toString().toLowerCase(Locale.ROOT);
        return config.getStringList("non-crafting-recipe-types").stream().anyMatch(type::equalsIgnoreCase);
    }

    private void addSlimefunLeaf(Map<IngredientKey, Long> totals, SlimefunItem item, long amount) {
        IngredientKey key = new IngredientKey("sf:" + item.getId(), plainName(item), item.getId());
        totals.merge(key, amount, SlimefunCalculatorCommand::add);
    }

    private void addVanillaLeaf(Map<IngredientKey, Long> totals, ItemStack stack, long amount) {
        String name = plainName(stack);
        String identity = stack.hasItemMeta() && stack.getItemMeta().hasDisplayName()
                ? "item:" + stack.getType().name() + ':' + name.toLowerCase(Locale.ROOT)
                : "minecraft:" + stack.getType().name();
        IngredientKey key = new IngredientKey(identity, name, "");
        totals.merge(key, amount, SlimefunCalculatorCommand::add);
    }

    private void sendCalculation(CommandSender sender, SlimefunItem target, Calculation calculation) {
        send(sender, message("header", "<gold><bold>SLIMEFUN CALCULATOR</bold></gold>"));
        send(sender, replace(replace(
                message("target", "<gray>Oggetto:</gray> <white>{item}</white> <dark_gray>[{id}]</dark_gray>"),
                "item", plainName(target)), "id", target.getId()));
        send(sender, replace(
                message("recipe-type", "<gray>Stazione:</gray> <aqua>{recipe_type}</aqua>"),
                "recipe_type", readable(target.getRecipeType().getKey().getKey())));
        int output = Math.max(1, target.getRecipeOutput().getAmount());
        if (output > 1) {
            send(sender, replace(replace(
                    message("output-batch", "<gray>Risultato:</gray> <white>{amount}× {item}</white>"),
                    "amount", INTEGER.format(output)), "item", plainName(target)));
        }
        send(sender, message("materials-title", "<gold>Materie prime base necessarie</gold>"));
        if (calculation.ingredients().isEmpty()) {
            send(sender, message("empty", "<gray>Nessuna materia prima trovata.</gray>"));
        } else {
            for (IngredientTotal total : calculation.ingredients()) {
                String source = total.key().slimefunId().isEmpty() ? "" : replace(
                        message("slimefun-source", " <dark_gray>[Slimefun: {id}]</dark_gray>"),
                        "id", total.key().slimefunId());
                String line = replace(replace(replace(
                        message("material", "<dark_gray>•</dark_gray> <yellow>{amount}×</yellow> <white>{material}</white>{source}"),
                        "amount", INTEGER.format(total.amount())), "material", total.key().name()), "source", source, false);
                send(sender, line);
            }
        }
        for (String warning : calculation.warnings()) {
            send(sender, replace(message("warning", "<yellow>Nota:</yellow> <gray>{warning}</gray>"), "warning", warning, false));
        }
    }

    private SlimefunItem findItem(String query) {
        SlimefunItem direct = SlimefunItem.getById(query);
        if (direct == null) direct = SlimefunItem.getById(query.toUpperCase(Locale.ROOT));
        if (direct != null && !direct.isDisabled()) return direct;

        String normalized = normalize(query);
        for (SlimefunItem item : Slimefun.getRegistry().getEnabledSlimefunItems()) {
            if (item.getId().equalsIgnoreCase(query) || normalize(plainName(item)).equals(normalized)) return item;
        }
        return null;
    }

    @Override
    public List<String> onTabComplete(
            @Nonnull CommandSender sender,
            @Nonnull Command command,
            @Nonnull String alias,
            @Nonnull String[] args) {
        if (!sender.hasPermission("slimefun.command.calculator")) return List.of();
        if (args.length == 1) return filtered(List.of("calc"), args[0]);
        if (args.length == 2 && args[0].equalsIgnoreCase("calc")) {
            List<String> ids = Slimefun.getRegistry().getEnabledSlimefunItems().stream()
                    .map(SlimefunItem::getId)
                    .sorted(String.CASE_INSENSITIVE_ORDER)
                    .toList();
            return filtered(ids, args[1]);
        }
        return List.of();
    }

    private List<String> filtered(List<String> values, String input) {
        String needle = input.toLowerCase(Locale.ROOT);
        List<String> result = new ArrayList<>();
        for (String value : values) {
            if (value.toLowerCase(Locale.ROOT).contains(needle)) result.add(value);
            if (result.size() >= MAX_SUGGESTIONS) break;
        }
        return result;
    }

    private void send(CommandSender sender, String miniMessage) {
        sender.sendMessage(component(miniMessage));
    }

    private Component component(String value) {
        return MINI_MESSAGE.deserialize(value);
    }

    private String message(String key, String fallback) {
        return config.getString("messages." + key, fallback);
    }

    private String replace(String template, String key, Object value) {
        return replace(template, key, value, true);
    }

    private String replace(String template, String key, Object value, boolean escape) {
        String replacement = String.valueOf(value);
        if (escape) replacement = MINI_MESSAGE.escapeTags(replacement);
        return template.replace('{' + key + '}', replacement);
    }

    private String plainName(SlimefunItem item) {
        return plainName(item.getItem());
    }

    private String plainName(ItemStack stack) {
        ItemMeta meta = stack.getItemMeta();
        if (meta != null && meta.hasDisplayName()) return ChatColor.stripColor(meta.getDisplayName());
        return readable(stack.getType().name());
    }

    private String readable(String value) {
        String normalized = value.replace('_', ' ').toLowerCase(Locale.ROOT);
        if (normalized.isBlank()) return normalized;
        return Character.toUpperCase(normalized.charAt(0)) + normalized.substring(1);
    }

    private String normalize(String value) {
        return ChatColor.stripColor(value).replace('_', ' ').trim().toLowerCase(Locale.ROOT);
    }

    private long ceilDiv(long value, long divisor) {
        return value / divisor + (value % divisor == 0 ? 0 : 1);
    }

    private long multiply(long left, long right) {
        if (left > Long.MAX_VALUE / Math.max(1L, right)) return Long.MAX_VALUE;
        return left * right;
    }

    private static long add(long left, long right) {
        if (Long.MAX_VALUE - left < right) return Long.MAX_VALUE;
        return left + right;
    }

    private record IngredientKey(String identity, String name, String slimefunId) {}
    private record IngredientTotal(IngredientKey key, long amount) {}
    private record Calculation(List<IngredientTotal> ingredients, List<String> warnings) {}
}
