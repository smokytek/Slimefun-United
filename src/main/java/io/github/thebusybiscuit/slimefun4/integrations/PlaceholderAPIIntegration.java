package io.github.thebusybiscuit.slimefun4.integrations;

import com.xzavier0722.mc.plugin.slimefun4.storage.controller.ProfileDataController;
import io.github.thebusybiscuit.slimefun4.api.player.PlayerProfile;
import io.github.thebusybiscuit.slimefun4.api.researches.Research;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import me.clip.placeholderapi.PlaceholderAPI;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

/**
 * This is our integration for {@link PlaceholderAPI}.
 *
 * @author TheBusyBiscuit
 *
 */
class PlaceholderAPIIntegration extends PlaceholderExpansion {

    private static final Pattern TOP_PLACEHOLDER =
            Pattern.compile("researches_top_(\\d+)_(name|value|percentage|entry)");

    private final Slimefun plugin;
    private final String version;
    private final String author;
    private volatile List<ResearchRankingEntry> researchLeaderboard = Collections.emptyList();

    public PlaceholderAPIIntegration(@Nonnull Slimefun plugin) {
        this.plugin = plugin;
        this.version = plugin.getDescription().getVersion();
        this.author = plugin.getDescription().getAuthors().toString();
        plugin.getServer()
                .getScheduler()
                .runTaskTimerAsynchronously(plugin, this::refreshResearchLeaderboard, 20L, 1200L);
    }

    @Nonnull
    @Override
    public String getIdentifier() {
        return "slimefun";
    }

    @Nonnull
    @Override
    public String getVersion() {
        return version;
    }

    @Nonnull
    @Override
    public String getAuthor() {
        return author;
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public boolean canRegister() {
        return true;
    }

    private boolean isPlaceholder(
            @Nullable OfflinePlayer p, boolean requiresProfile, @Nonnull String params, @Nonnull String placeholder) {
        if (requiresProfile) {
            if (p != null && placeholder.equals(params)) {
                PlayerProfile.request(p);
                return true;
            } else {
                return false;
            }
        } else {
            return placeholder.equals(params);
        }
    }

    @Override
    public String onRequest(@Nullable OfflinePlayer p, @Nonnull String params) {
        if (isPlaceholder(p, false, params, "researches_rank")) {
            return getResearchRank(p);
        }

        if (isPlaceholder(p, false, params, "researches_rank_total")) {
            return String.valueOf(researchLeaderboard.size());
        }

        Matcher topMatcher = TOP_PLACEHOLDER.matcher(params);
        if (topMatcher.matches()) {
            return getTopResearchPlaceholder(topMatcher);
        }

        if (isPlaceholder(p, true, params, "researches_total_xp_levels_spent")) {
            Optional<PlayerProfile> profile = PlayerProfile.find(p);

            if (profile.isPresent()) {
                Stream<Research> stream = profile.get().getResearches().stream();
                return String.valueOf(stream.mapToInt(Research::getLevelCost).sum());
            } else if (p instanceof Player player) {
                return getProfilePlaceholder(player);
            }
        }

        if (isPlaceholder(p, true, params, "researches_total_researches_unlocked")) {
            Optional<PlayerProfile> profile = PlayerProfile.find(p);

            if (profile.isPresent()) {
                Set<Research> set = profile.get().getResearches();
                return String.valueOf(set.size());
            } else if (p instanceof Player player) {
                return getProfilePlaceholder(player);
            }
        }

        if (isPlaceholder(p, false, params, "researches_total_researches")) {
            return String.valueOf(Slimefun.getRegistry().getResearches().size());
        }

        if (isPlaceholder(p, true, params, "researches_percentage_researches_unlocked")) {
            Optional<PlayerProfile> profile = PlayerProfile.find(p);

            if (profile.isPresent()) {
                Set<Research> set = profile.get().getResearches();
                return String.valueOf(Math.round(((set.size() * 100.0F)
                                        / Slimefun.getRegistry().getResearches().size())
                                * 100.0F)
                        / 100.0F);
            } else if (p instanceof Player player) {
                return getProfilePlaceholder(player);
            }
        }

        if (isPlaceholder(p, true, params, "researches_title")) {
            Optional<PlayerProfile> profile = PlayerProfile.find(p);

            if (profile.isPresent()) {
                return profile.get().getTitle();
            } else if (p instanceof Player player) {
                return getProfilePlaceholder(player);
            }
        }

        if (isPlaceholder(p, false, params, "gps_complexity") && p != null) {
            return String.valueOf(Slimefun.getGPSNetwork().getNetworkComplexity(p.getUniqueId()));
        }

        if (isPlaceholder(p, false, params, "timings_lag")) {
            return Slimefun.getProfiler().getTime();
        }

        if (isPlaceholder(p, false, params, "language") && p instanceof Player player) {
            return Slimefun.getLocalization().getLanguage(player).getName(player);
        }

        return null;
    }

    private void refreshResearchLeaderboard() {
        try {
            ProfileDataController controller = Slimefun.getDatabaseManager().getProfileDataController();
            if (controller == null) {
                return;
            }

            Map<String, Integer> counts = controller.getResearchCounts();
            Map<String, String> names = controller.getPlayerNames();
            List<ResearchRankingEntry> updated = new ArrayList<>(names.size());

            for (Map.Entry<String, String> entry : names.entrySet()) {
                try {
                    UUID uuid = UUID.fromString(entry.getKey());
                    updated.add(
                            new ResearchRankingEntry(uuid, entry.getValue(), counts.getOrDefault(entry.getKey(), 0)));
                } catch (IllegalArgumentException ignored) {
                    // Ignore malformed legacy UUID entries.
                }
            }

            updated.sort(Comparator.comparingInt(ResearchRankingEntry::researches)
                    .reversed()
                    .thenComparing(ResearchRankingEntry::name, String.CASE_INSENSITIVE_ORDER));
            researchLeaderboard = List.copyOf(updated);
        } catch (Exception ex) {
            plugin.getLogger().log(Level.WARNING, "Impossibile aggiornare la classifica delle ricerche", ex);
        }
    }

    @Nonnull
    private String getResearchRank(@Nullable OfflinePlayer player) {
        if (player == null) {
            return "0";
        }

        UUID uuid = player.getUniqueId();
        List<ResearchRankingEntry> leaderboard = researchLeaderboard;
        for (int i = 0; i < leaderboard.size(); i++) {
            if (leaderboard.get(i).uuid().equals(uuid)) {
                return String.valueOf(i + 1);
            }
        }
        return "0";
    }

    @Nonnull
    private String getTopResearchPlaceholder(@Nonnull Matcher matcher) {
        int position;
        try {
            position = Integer.parseInt(matcher.group(1));
        } catch (NumberFormatException ex) {
            return "";
        }

        List<ResearchRankingEntry> leaderboard = researchLeaderboard;
        if (position < 1 || position > leaderboard.size()) {
            return "";
        }

        ResearchRankingEntry entry = leaderboard.get(position - 1);
        return switch (matcher.group(2)) {
            case "name" -> entry.name();
            case "value" -> String.valueOf(entry.researches());
            case "percentage" -> getResearchPercentage(entry.researches());
            case "entry" -> entry.name() + " - " + entry.researches();
            default -> "";
        };
    }

    @Nonnull
    private String getResearchPercentage(int unlocked) {
        int total = Slimefun.getRegistry().getResearches().size();
        if (total == 0) {
            return "0";
        }
        return String.valueOf(Math.round(((unlocked * 100.0F) / total) * 100.0F) / 100.0F);
    }

    private record ResearchRankingEntry(UUID uuid, String name, int researches) {}

    @Nonnull
    private String getProfilePlaceholder(@Nonnull Player p) {
        return Slimefun.getLocalization().getMessage(p, "placeholderapi.profile-loading");
    }
}
