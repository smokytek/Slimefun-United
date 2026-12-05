package io.github.thebusybiscuit.slimefun4.core.commands.subcommands;

import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun4.core.commands.SlimefunCommand;
import io.github.thebusybiscuit.slimefun4.core.commands.SubCommand;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import io.github.thebusybiscuit.slimefun4.integrations.PlacedModelRegistry;
import io.github.thebusybiscuit.slimefun4.integrations.PlacedModelRegistry.Mode;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.Locale;
import org.bukkit.command.CommandSender;

class PlacedModelsCommand extends SubCommand {

    private static final int PAGE_SIZE = 8;

    PlacedModelsCommand(Slimefun plugin, SlimefunCommand command) {
        super(plugin, command, "models", false);
    }

    @Override
    public void onExecute(CommandSender sender, String[] args) {
        if (!sender.hasPermission("slimefun.command.models")) {
            Slimefun.getLocalization().sendMessage(sender, "messages.no-permission", true);
            return;
        }

        var models = Slimefun.getPlacedModels();
        if (args.length == 1) {
            var counts = new EnumMap<Mode, Integer>(Mode.class);
            for (SlimefunItem item : Slimefun.getRegistry().getEnabledSlimefunItems()) {
                var mode = models.resolve(item, item.getItem().getType()).mode();
                counts.merge(mode, 1, Integer::sum);
            }
            sender.sendMessage("Modelli piazzati attivi: REAL_NOTE " + counts.getOrDefault(Mode.REAL_NOTE, 0)
                    + ", furniture " + counts.getOrDefault(Mode.FURNITURE, 0)
                    + ", item display " + counts.getOrDefault(Mode.ITEM_DISPLAY, 0)
                    + ", overlay " + counts.getOrDefault(Mode.OVERLAY, 0));
            sender.sendMessage("/sf models list [pagina] · /sf models <ID Slimefun> · /sf models reload");
        } else if (args[1].equalsIgnoreCase("list")) {
            showList(sender, models, args);
        } else if (args[1].equalsIgnoreCase("reload")) {
            if (models.reload()) {
                sender.sendMessage("Configurazione e registro dei modelli aggiornati.");
            } else {
                sender.sendMessage("Impossibile rileggere config/placed-models.yml. Controlla la console.");
            }
        } else {
            SlimefunItem item = SlimefunItem.getById(args[1].toUpperCase(Locale.ROOT));
            if (item == null) {
                sender.sendMessage("ID Slimefun sconosciuto: " + args[1]);
                return;
            }
            var model = models.resolve(item, item.getItem().getType());
            sender.sendMessage(item.getId() + " → " + model.id() + " · " + model.mode() + " · " + model.detail());
        }
    }

    private void showList(CommandSender sender, PlacedModelRegistry models, String[] args) {
        int page = 1;
        if (args.length >= 3) {
            try {
                page = Integer.parseInt(args[2]);
            } catch (NumberFormatException ex) {
                sender.sendMessage("Uso: /sf models list [pagina]");
                return;
            }
        }

        var entries = new ArrayList<String>();
        for (SlimefunItem item : Slimefun.getRegistry().getEnabledSlimefunItems()) {
            if (!item.getItem().getType().isBlock()) {
                continue;
            }
            var model = models.resolve(item, item.getItem().getType());
            if (model.mode() != Mode.VANILLA || models.hasPlacedModel(model.id())) {
                entries.add(item.getId() + " → " + model.id() + " · " + model.mode() + " · " + model.detail());
            }
        }

        if (entries.isEmpty()) {
            sender.sendMessage("Nessun abbinamento trovato per i modelli piazzati.");
            return;
        }
        int pages = Math.ceilDiv(entries.size(), PAGE_SIZE);
        if (page < 1 || page > pages) {
            sender.sendMessage("Scegli una pagina da 1 a " + pages + ".");
            return;
        }

        entries.sort(String::compareTo);
        int start = (page - 1) * PAGE_SIZE;
        sender.sendMessage("Abbinamenti dei modelli · pagina " + page + "/" + pages);
        entries.subList(start, Math.min(start + PAGE_SIZE, entries.size())).forEach(sender::sendMessage);
    }
}
