package io.github.thebusybiscuit.slimefun4.implementation;

import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bukkit.configuration.ConfigurationSection;

final class ItalianLoreTemplates {

    private static final Pattern TOKEN = Pattern.compile("%sftrlore_([^%]+)%");
    private static final Pattern ARGUMENT = Pattern.compile("\\{(\\d+)\\}");
    private static final int MAX_NESTING = 12;
    private final ConfigurationSection config;

    ItalianLoreTemplates(ConfigurationSection config) {
        this.config = config;
    }

    String resolve(String text) {
        return resolve(text, 0);
    }

    private String resolve(String text, int depth) {
        return TOKEN.matcher(text).replaceAll(match -> {
            String token = match.group(1);
            String translated = depth < MAX_NESTING ? formatToken(token) : null;
            return Matcher.quoteReplacement(translated == null
                    ? "&c[Traduzione lore non valida: " + token + "]"
                    : resolve(translated, depth + 1));
        });
    }

    private String formatToken(String token) {
        // A split limit preserves suffixes containing underscores, for example for Power.
        String[] parts = token.split("_", 3);
        String[] args = Arrays.copyOfRange(parts, 1, parts.length);
        return switch (parts[0]) {
            case "Machine" -> args.length == 2 ? format("Machine.Format",
                    config.getString("Machine.TierColor." + args[0], ""),
                    config.getString("Machine.Tier." + args[0], args[0]),
                    config.getString("Machine.Type." + args[1], args[1])) : null;
            case "Radioactive" -> args.length == 1
                    ? format(parts[0], config.getString("Radioactivity." + args[0], args[0])) : null;
            case "Material" -> args.length == 1
                    ? format(parts[0], config.getString("Materials." + args[0], args[0])) : null;
            default -> format(parts[0], args);
        };
    }

    private String format(String key, String... args) {
        if (!config.isString(key)) {
            return null;
        }

        return ARGUMENT.matcher(config.getString(key)).replaceAll(match -> {
            try {
                int index = Integer.parseInt(match.group(1));
                return Matcher.quoteReplacement(index < args.length ? args[index] : match.group());
            } catch (NumberFormatException ex) {
                return Matcher.quoteReplacement(match.group());
            }
        });
    }
}
