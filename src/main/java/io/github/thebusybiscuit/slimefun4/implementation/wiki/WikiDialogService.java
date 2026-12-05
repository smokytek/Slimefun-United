package io.github.thebusybiscuit.slimefun4.implementation.wiki;

import io.github.thebusybiscuit.slimefun4.api.items.ItemGroup;
import io.github.thebusybiscuit.slimefun4.api.items.ItemSetting;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun4.api.items.groups.FlexItemGroup;
import io.github.thebusybiscuit.slimefun4.api.items.groups.NestedItemGroup;
import io.github.thebusybiscuit.slimefun4.api.items.groups.SubItemGroup;
import io.github.thebusybiscuit.slimefun4.api.player.PlayerProfile;
import io.github.thebusybiscuit.slimefun4.api.researches.Research;
import io.github.thebusybiscuit.slimefun4.core.attributes.EnergyNetComponent;
import io.github.thebusybiscuit.slimefun4.core.config.ReloadableYaml;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import javax.annotation.Nonnull;
import me.clip.placeholderapi.PlaceholderAPI;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

/** Native Paper dialog frontend for the Italian Slimefun documentation. */
public final class WikiDialogService implements CommandExecutor {

    private static final MiniMessage MINI_MESSAGE = MiniMessage.miniMessage();
    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();

    private final Slimefun plugin;
    private YamlConfiguration config = new YamlConfiguration();

    public WikiDialogService(@Nonnull Slimefun plugin) {
        this.plugin = plugin;
        reloadConfiguration();
    }

    public void register() {
        PluginCommand command = plugin.getCommand("wiki");
        if (command == null) {
            plugin.getLogger().severe("Impossibile registrare /wiki: comando assente da plugin.yml");
            return;
        }
        command.setExecutor(this);
    }

    public boolean reloadConfiguration() {
        var loaded = new YamlConfiguration();
        if (!ReloadableYaml.loadResource(plugin, "wiki.yml", loaded)) return false;
        config = loaded;
        return true;
    }

    @Override
    public boolean onCommand(
            @Nonnull CommandSender sender, @Nonnull Command command, @Nonnull String label, @Nonnull String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(plain(text("console", "<red>Questo comando può essere utilizzato soltanto in gioco.</red>")));
            return true;
        }
        if (!config.getBoolean("enabled", true)) {
            player.sendMessage(component("<red>La wiki è momentaneamente disabilitata.</red>", player));
            return true;
        }

        PlayerProfile.get(player, profile -> Bukkit.getScheduler().runTask(plugin, () -> route(player, profile, args)));
        return true;
    }

    private void route(Player player, PlayerProfile profile, String[] args) {
        if (!player.isOnline()) return;
        if (args.length == 0) {
            openCategories(player, profile, 1);
            return;
        }

        try {
            switch (args[0].toLowerCase(Locale.ROOT)) {
                case "categories" -> openCategories(player, profile, page(args, 1));
                case "group" -> openGroup(player, profile, key(args, 1), page(args, 2));
                case "subgroup" -> openSubGroup(player, profile, key(args, 1), page(args, 2));
                case "child" -> openChild(player, profile, key(args, 1), key(args, 2), page(args, 3));
                case "item" -> openItem(player, profile, args.length > 1 ? args[1] : "", page(args, 2));
                case "close" -> player.closeDialog();
                default -> player.sendMessage(component(text("unknown", "<red>Pagina wiki non trovata.</red>"), player));
            }
        } catch (IllegalArgumentException ex) {
            player.sendMessage(component(text("unknown", "<red>Pagina wiki non trovata.</red>"), player));
        }
    }

    private void openCategories(Player player, PlayerProfile profile, int requestedPage) {
        Set<NamespacedKey> childGroups = Slimefun.getRegistry().getAllItemGroups().stream()
                .flatMap(group -> subGroups(group).stream())
                .map(ItemGroup::getKey)
                .collect(java.util.stream.Collectors.toSet());
        List<ItemGroup> groups = Slimefun.getRegistry().getAllItemGroups().stream()
                .filter(group -> !(group instanceof SubItemGroup))
                .filter(group -> !childGroups.contains(group.getKey()))
                .filter(this::included)
                .filter(group -> visible(group, player))
                .sorted(Comparator.comparingInt(ItemGroup::getTier))
                .toList();
        int perPage = positive("layout.categories-per-page", 15);
        Page<ItemGroup> page = page(groups, requestedPage, perPage);
        List<ActionButton> buttons = new ArrayList<>();
        for (ItemGroup group : page.values()) {
            buttons.add(button(
                    replace(text("category-button", "<yellow>{category}</yellow>"), "{category}", group.getDisplayName(player)),
                    "/wiki group " + group.getKey() + " 1",
                    player));
        }
        navigation(buttons, "/wiki categories ", page, null, player);
        String title = replace(replace(text("categories", "<gold>Categorie</gold> • {page}/{pages}"), "{page}", page.current()), "{pages}", page.total());
        show(player, title, List.of(text("title", "<gold><bold>Wiki Slimefun</bold></gold>")), buttons);
    }

    private void openGroup(Player player, PlayerProfile profile, NamespacedKey key, int requestedPage) {
        ItemGroup group = group(key);
        if (group == null || !included(group)) {
            unknown(player);
            return;
        }
        List<ItemGroup> registeredChildren = subGroups(group);
        if (!registeredChildren.isEmpty()) {
            List<ItemGroup> subgroups = registeredChildren.stream()
                    .filter(this::included)
                    .filter(subgroup -> visible(subgroup, player))
                    .toList();
            int perPage = positive("layout.subcategories-per-page", 15);
            Page<ItemGroup> page = page(subgroups, requestedPage, perPage);
            List<ActionButton> buttons = new ArrayList<>();
            for (ItemGroup subgroup : page.values()) {
                buttons.add(button(
                        replace(text("category-button", "<yellow>{category}</yellow>"), "{category}", subgroup.getDisplayName(player)),
                        "/wiki child " + subgroup.getKey() + " " + group.getKey() + " 1",
                        player));
            }
            navigation(buttons, "/wiki group " + key + " ", page, "/wiki", player);
            show(player, replace(text("subcategories", "<gold>{category}</gold> • Sottocategorie"), "{category}", group.getDisplayName(player)), List.of(), buttons);
            return;
        }
        openItems(player, profile, group, requestedPage, "/wiki", "/wiki group " + key + " ");
    }

    private void openSubGroup(Player player, PlayerProfile profile, NamespacedKey key, int requestedPage) {
        ItemGroup raw = group(key);
        if (!(raw instanceof SubItemGroup subgroup) || !included(subgroup)) {
            unknown(player);
            return;
        }
        openItems(
                player,
                profile,
                subgroup,
                requestedPage,
                "/wiki group " + subgroup.getParent().getKey() + " 1",
                "/wiki subgroup " + key + " ");
    }

    private void openChild(
            Player player, PlayerProfile profile, NamespacedKey key, NamespacedKey parent, int requestedPage) {
        ItemGroup child = group(key);
        ItemGroup parentGroup = group(parent);
        if (child == null || parentGroup == null || !subGroups(parentGroup).contains(child) || !included(child)) {
            unknown(player);
            return;
        }
        openItems(
                player,
                profile,
                child,
                requestedPage,
                "/wiki group " + parent + " 1",
                "/wiki child " + key + " " + parent + " ");
    }

    private void openItems(
            Player player, PlayerProfile profile, ItemGroup group, int requestedPage, String back, String pageCommand) {
        List<SlimefunItem> items = group.getItems().stream()
                .filter(item -> !item.isHidden() && !item.isDisabledIn(player.getWorld()))
                .filter(this::included)
                .toList();
        int perPage = positive("layout.items-per-page", 12);
        Page<SlimefunItem> page = page(items, requestedPage, perPage);
        List<ActionButton> buttons = new ArrayList<>();
        for (SlimefunItem item : page.values()) {
            boolean unlocked = profile.hasUnlocked(item.getResearch());
            String lock = config.getString("placeholders." + (unlocked ? "unlocked" : "locked"), unlocked ? "%img_unlock%" : "%img_lock%");
            String label = text("item-button", "{lock} <yellow>{item}</yellow>");
            label = replace(replace(label, "{lock}", lock), "{item}", itemName(item));
            buttons.add(button(label, "/wiki item " + item.getId(), player));
        }
        navigation(buttons, pageCommand, page, back, player);
        String title = text("items", "<gold>{category}</gold> • Oggetti • {page}/{pages}");
        title = replace(replace(replace(title, "{category}", group.getDisplayName(player)), "{page}", page.current()), "{pages}", page.total());
        show(player, title, page.values().isEmpty() ? List.of(text("empty", "<gray>Nessun contenuto disponibile.</gray>")) : List.of(), buttons);
    }

    private void openItem(Player player, PlayerProfile profile, String id, int requestedPage) {
        SlimefunItem item = SlimefunItem.getById(id.toUpperCase(Locale.ROOT));
        if (item == null || !included(item)) {
            unknown(player);
            return;
        }
        List<String> allLines = itemBody(player, profile, item);
        Page<String> page = page(allLines, requestedPage, positive("layout.item-lines-per-page", 12));
        List<String> body = new ArrayList<>();
        if (itemPanelAvailable()) body.add(config.getString("placeholders.panel", "%img_wiki_panel%"));
        body.addAll(page.values());
        List<ActionButton> buttons = new ArrayList<>();
        String back = item.getItemGroup() instanceof SubItemGroup
                ? "/wiki subgroup " + item.getItemGroup().getKey() + " 1"
                : "/wiki group " + item.getItemGroup().getKey() + " 1";
        if (page.current() > 1) {
            buttons.add(button(text("previous", "<gray>← Pagina precedente</gray>"), "/wiki item " + item.getId() + " " + (page.current() - 1), player));
        }
        if (page.current() < page.total()) {
            buttons.add(button(text("next", "<gray>Pagina successiva →</gray>"), "/wiki item " + item.getId() + " " + (page.current() + 1), player));
        }
        buttons.add(button(text("back", "<gray>← Indietro</gray>"), back, player));
        buttons.add(button(text("close", "<red>Chiudi</red>"), "/wiki close", player));
        String title = replace(text("item", "<gold>{item}</gold> • {page}/{pages}"), "{item}", itemName(item));
        title = replace(replace(title, "{page}", page.current()), "{pages}", page.total());
        show(player, title, body, buttons, positive("layout.item-body-width", 190));
    }

    private List<String> itemBody(Player player, PlayerProfile profile, SlimefunItem item) {
        List<String> lines = new ArrayList<>();
        addSection(lines, "Informazioni");
        lines.add("<gray><sc>ID</sc></gray> <dark_gray>•</dark_gray> <white>" + item.getId() + "</white>");
        lines.add("<gray><sc>Addon</sc></gray> <dark_gray>•</dark_gray> <white>" + item.getAddon().getName() + "</white>");
        Research research = item.getResearch();
        boolean unlocked = profile.hasUnlocked(research);
        lines.add(unlocked ? text("status-unlocked", "<green>Ricerca sbloccata</green>") : text("status-locked", "<red>Ricerca non sbloccata</red>"));
        if (research != null) {
            addSection(lines, "Ricerca");
            lines.add("<gray><sc>Nome</sc></gray> <dark_gray>•</dark_gray> <white>" + escape(research.getName(player)) + "</white>");
            lines.add("<gray><sc>Costo</sc></gray> <dark_gray>•</dark_gray> <white>" + research.getLevelCost() + " livelli XP</white>");
        }

        ConfigurationSection section = config.getConfigurationSection("items." + item.getId());
        List<String> description = section == null ? List.of() : section.getStringList("description");
        List<String> usage = section == null ? List.of() : section.getStringList("usage");
        if (!description.isEmpty()) {
            addSection(lines, "Descrizione");
            lines.addAll(description);
        } else {
            List<String> lore = lore(item.getItem());
            if (!lore.isEmpty()) {
                addSection(lines, "Descrizione");
                lore.forEach(line -> lines.add("<gray>" + escape(line) + "</gray>"));
            }
        }
        if (!usage.isEmpty()) {
            addSection(lines, "Utilizzo");
            lines.addAll(usage);
        }

        addSection(lines, "Creazione");
        lines.add("<gray>Stazione:</gray> <white>" + escape(itemName(item.getRecipeType().getItem(player))) + "</white>");
        List<String> ingredients = ingredients(item.getRecipe());
        lines.add("<gray>Ingredienti:</gray> <white>" + escape(ingredients.isEmpty() ? "Nessuno" : String.join(", ", ingredients)) + "</white>");

        if (item instanceof EnergyNetComponent energy) {
            addSection(lines, "Energia");
            lines.add("<gray>Tipo:</gray> <white>" + escape(readable(energy.getEnergyComponentType().name())) + "</white>");
            lines.add("<gray>Capacità:</gray> <white>" + energy.getCapacityLong() + " J</white>");
        }
        appendNumericProperties(lines, item);

        if (!item.getItemSettings().isEmpty()) {
            addSection(lines, "Impostazioni");
            for (ItemSetting<?> setting : item.getItemSettings()) {
                lines.add("<gray>" + escape(readable(setting.getKey())) + ":</gray> <white>" + escape(String.valueOf(setting.getValue())) + "</white>");
            }
        }
        return lines;
    }

    private void appendNumericProperties(List<String> lines, SlimefunItem item) {
        Set<String> emitted = new LinkedHashSet<>();
        appendGetter(lines, item, emitted, "getEnergyConsumption", "Consumo", " J");
        appendGetter(lines, item, emitted, "getEnergyProduction", "Produzione", " J");
        appendGetter(lines, item, emitted, "getSpeed", "Velocità", "");
        appendGetter(lines, item, emitted, "getProcessingSpeed", "Velocità di lavorazione", "");
        appendGetter(lines, item, emitted, "getEfficiency", "Efficienza", "");
    }

    private void appendGetter(List<String> lines, SlimefunItem item, Set<String> emitted, String methodName, String label, String suffix) {
        try {
            Method method = item.getClass().getMethod(methodName);
            if (method.getParameterCount() != 0 || !Number.class.isAssignableFrom(box(method.getReturnType()))) return;
            Object value = method.invoke(item);
            String entry = label + ':';
            if (value != null && emitted.add(entry)) lines.add("<gray>" + label + ":</gray> <white>" + value + suffix + "</white>");
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Optional metadata: addons are not required to expose these getters.
        }
    }

    private Class<?> box(Class<?> type) {
        if (type == int.class) return Integer.class;
        if (type == long.class) return Long.class;
        if (type == double.class) return Double.class;
        if (type == float.class) return Float.class;
        if (type == short.class) return Short.class;
        if (type == byte.class) return Byte.class;
        return type;
    }

    private void navigation(List<ActionButton> buttons, String pageCommand, Page<?> page, String back, Player player) {
        if (page.current() > 1) buttons.add(button(text("previous", "<gray>← Pagina precedente</gray>"), pageCommand + (page.current() - 1), player));
        if (page.current() < page.total()) buttons.add(button(text("next", "<gray>Pagina successiva →</gray>"), pageCommand + (page.current() + 1), player));
        if (back != null) buttons.add(button(text("back", "<gray>← Indietro</gray>"), back, player));
        buttons.add(button(text("close", "<red>Chiudi</red>"), "/wiki close", player));
    }

    private void show(Player player, String title, List<String> bodyLines, List<ActionButton> buttons) {
        show(player, title, bodyLines, buttons, 500);
    }

    private void show(Player player, String title, List<String> bodyLines, List<ActionButton> buttons, int bodyWidth) {
        List<DialogBody> body = bodyLines.stream()
                .<DialogBody>map(line -> DialogBody.plainMessage(component(line, player), bodyWidth))
                .toList();
        Dialog dialog = Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(component(title, player))
                        .canCloseWithEscape(true)
                        .afterAction(DialogBase.DialogAfterAction.CLOSE)
                        .body(body)
                        .build())
                .type(DialogType.multiAction(buttons, null, positive("layout.columns", 3))));
        player.showDialog(dialog);
    }

    private ActionButton button(String label, String command, Player player) {
        return ActionButton.create(
                component(label, player),
                null,
                positive("layout.button-width", 200),
                DialogAction.staticAction(ClickEvent.runCommand(command)));
    }

    private Component component(String input, Player player) {
        String parsed = input == null ? "" : input;
        if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) parsed = PlaceholderAPI.setPlaceholders(player, parsed);
        // Compatibility with wiki.yml files generated before 1.1.3.
        parsed = parsed.replace("<dark_gold>", "<#8a6500>").replace("</dark_gold>", "</#8a6500>");
        parsed = SmallCaps.apply(parsed);
        try {
            return MINI_MESSAGE.deserialize(parsed);
        } catch (RuntimeException ignored) {
            return Component.text(ChatColor.stripColor(ChatColor.translateAlternateColorCodes('&', parsed)));
        }
    }

    private boolean itemPanelAvailable() {
        return config.getBoolean("layout.item-panel-enabled", true)
                && Bukkit.getPluginManager().isPluginEnabled("ItemsAdder")
                && Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI");
    }

    private void addSection(List<String> lines, String name) {
        String format = lines.isEmpty()
                ? text("section", "<gold><sc>{section}</sc></gold>")
                : text("section-divider", "<#8a6500>━━━━</#8a6500> <gold><sc>{section}</sc></gold> <#8a6500>━━━━</#8a6500>");
        lines.add(replace(format, "{section}", name));
    }

    private boolean included(ItemGroup group) {
        return group.getAddon() != null && included(group.getAddon().getName());
    }

    private boolean included(SlimefunItem item) {
        return included(item.getAddon().getName());
    }

    private boolean included(String addon) {
        List<String> configured = config.getStringList("included-addons");
        return configured.isEmpty() || configured.stream().anyMatch(name -> name.equalsIgnoreCase(addon));
    }

    private boolean visible(ItemGroup group, Player player) {
        List<ItemGroup> children = subGroups(group);
        if (!children.isEmpty()) return children.stream().anyMatch(child -> visible(child, player));
        if (group instanceof FlexItemGroup) return false;
        return group.isVisible(player);
    }

    /** Supports both native NestedItemGroup and InfinityLib MultiGroup without a hard addon dependency. */
    private List<ItemGroup> subGroups(ItemGroup group) {
        if (group instanceof NestedItemGroup nested) return new ArrayList<>(nested.getSubGroups());
        if (!(group instanceof FlexItemGroup) || !group.getClass().getSimpleName().equals("MultiGroup")) return List.of();
        try {
            Field field = group.getClass().getDeclaredField("subGroups");
            field.setAccessible(true);
            Object value = field.get(group);
            if (value instanceof ItemGroup[] groups) return List.of(groups);
            if (value instanceof List<?> values) return values.stream().filter(ItemGroup.class::isInstance).map(ItemGroup.class::cast).toList();
        } catch (ReflectiveOperationException | RuntimeException ex) {
            plugin.getLogger().warning("Impossibile leggere le sottocategorie di " + group.getKey() + ": " + ex.getMessage());
        }
        return List.of();
    }

    private ItemGroup group(NamespacedKey key) {
        return Slimefun.getRegistry().getAllItemGroups().stream().filter(group -> group.getKey().equals(key)).findFirst().orElse(null);
    }

    private NamespacedKey key(String[] args, int index) {
        if (args.length <= index) throw new IllegalArgumentException("missing key");
        NamespacedKey key = NamespacedKey.fromString(args[index]);
        if (key == null) throw new IllegalArgumentException("invalid key");
        return key;
    }

    private int page(String[] args, int index) {
        if (args.length <= index) return 1;
        try {
            return Math.max(1, Integer.parseInt(args[index]));
        } catch (NumberFormatException ignored) {
            return 1;
        }
    }

    private <T> Page<T> page(List<T> values, int requested, int perPage) {
        int total = Math.max(1, (values.size() + perPage - 1) / perPage);
        int current = Math.min(Math.max(1, requested), total);
        int from = Math.min(values.size(), (current - 1) * perPage);
        int to = Math.min(values.size(), from + perPage);
        return new Page<>(values.subList(from, to), current, total);
    }

    private List<String> ingredients(ItemStack[] recipe) {
        List<String> result = new ArrayList<>();
        for (ItemStack ingredient : recipe) {
            if (ingredient == null || ingredient.getType().isAir()) continue;
            String name = itemName(ingredient);
            String value = ingredient.getAmount() > 1 ? ingredient.getAmount() + "× " + name : name;
            if (!result.contains(value)) result.add(value);
        }
        return result;
    }

    private List<String> lore(ItemStack stack) {
        ItemMeta meta = stack.getItemMeta();
        if (meta == null || !meta.hasLore() || meta.getLore() == null) return List.of();
        return meta.getLore().stream()
                .map(line -> ChatColor.stripColor(line).trim())
                .filter(line -> !line.isBlank())
                .toList();
    }

    private String itemName(SlimefunItem item) {
        return itemName(item.getItem());
    }

    private String itemName(ItemStack stack) {
        ItemMeta meta = stack.getItemMeta();
        if (meta != null && meta.hasDisplayName()) return ChatColor.stripColor(meta.getDisplayName());
        return readable(stack.getType().name());
    }

    private String readable(String value) {
        String normalized = value.replace('_', ' ').toLowerCase(Locale.ROOT);
        if (normalized.isBlank()) return normalized;
        return Character.toUpperCase(normalized.charAt(0)) + normalized.substring(1);
    }

    private int positive(String path, int fallback) {
        return Math.max(1, config.getInt(path, fallback));
    }

    private String text(String key, String fallback) {
        return config.getString("texts." + key, fallback);
    }

    private String replace(String input, String token, Object value) {
        return input.replace(token, escape(String.valueOf(value)));
    }

    private String escape(String input) {
        return input == null ? "" : input.replace("<", "\\<");
    }

    private String plain(String miniMessage) {
        return PLAIN.serialize(MINI_MESSAGE.deserialize(SmallCaps.apply(miniMessage)));
    }

    private void unknown(Player player) {
        player.sendMessage(component(text("unknown", "<red>Pagina wiki non trovata.</red>"), player));
    }

    private record Page<T>(List<T> values, int current, int total) {}
}
