package ac.jester.anticheat.platform.bukkit.utils.placeholder;

import ac.grim.grimac.api.AbstractCheck;
import ac.grim.grimac.api.GrimUser;
import ac.jester.anticheat.GrimAPI;
import ac.jester.anticheat.checks.Check;
import ac.jester.anticheat.player.GrimPlayer;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

public class PlaceholderAPIExpansion extends PlaceholderExpansion {
    @Override
    public @NotNull String getIdentifier() {
        return "jester";
    }

    @Override
    public @NotNull String getAuthor() {
        return String.join(", ", GrimAPI.INSTANCE.getGrimPlugin().getDescription().getAuthors());
    }

    @Override
    public @NotNull String getVersion() {
        return GrimAPI.INSTANCE.getExternalAPI().getGrimVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public @NotNull List<String> getPlaceholders() {
        Set<String> placeholders = new LinkedHashSet<>();
        placeholders.add("%jester_version%");
        placeholders.add("%jester_plugin_version%");
        placeholders.add("%jester_tps%");
        placeholders.add("%jester_tracked_players%");
        placeholders.add("%jester_global_violations%");
        placeholders.add("%jester_frozen_count%");
        placeholders.add("%jester_ping%");
        placeholders.add("%jester_keepalive_ping%");
        placeholders.add("%jester_brand%");
        placeholders.add("%jester_client_version%");
        placeholders.add("%jester_bedrock%");
        placeholders.add("%jester_vl%");
        placeholders.add("%jester_vl_<check>%");
        placeholders.add("%jester_alerts%");
        placeholders.add("%jester_verbose%");
        placeholders.add("%jester_frozen%");
        placeholders.add("%jester_h_sensitivity%");
        placeholders.add("%jester_v_sensitivity%");
        placeholders.add("%jester_fast_math%");

        for (String s : GrimAPI.INSTANCE.getExternalAPI().getStaticReplacements().keySet()) {
            placeholders.add(s.equals("%jester_version%") ? "%jester_version%" : "%jester_" + s.replace("%", "") + "%");
        }
        for (String s : GrimAPI.INSTANCE.getExternalAPI().getVariableReplacements().keySet()) {
            placeholders.add(s.equals("%player%") ? "%jester_player%" : "%jester_player_" + s.replace("%", "") + "%");
        }
        return new ArrayList<>(placeholders);
    }

    @Override
    public String onRequest(OfflinePlayer offlinePlayer, @NotNull String params) {
        String key = params.toLowerCase(Locale.ROOT);

        switch (key) {
            case "version":
            case "plugin_version":
                return GrimAPI.INSTANCE.getExternalAPI().getGrimVersion();
            case "tps":
                return String.format(Locale.US, "%.2f", GrimAPI.INSTANCE.getPlatformServer().getTPS());
            case "tracked_players":
                return String.valueOf(GrimAPI.INSTANCE.getPlayerDataManager().size());
            case "frozen_count":
                return String.valueOf(GrimAPI.INSTANCE.getFreezeManager().getFrozenPlayers().size());
            case "global_violations": {
                int total = 0;
                for (GrimPlayer gp : GrimAPI.INSTANCE.getPlayerDataManager().getEntries()) {
                    total += getTotalViolations(gp);
                }
                return String.valueOf(total);
            }
            default:
                break;
        }

        for (Map.Entry<String, String> entry : GrimAPI.INSTANCE.getExternalAPI().getStaticReplacements().entrySet()) {
            String staticKey = entry.getKey().equals("%jester_version%")
                    ? "version"
                    : entry.getKey().replace("%", "");
            if (params.equalsIgnoreCase(staticKey)) {
                return entry.getValue();
            }
        }

        if (!(offlinePlayer instanceof Player player)) {
            return null;
        }

        switch (key) {
            case "alerts":
                return String.valueOf(GrimAPI.INSTANCE.getAlertManager().hasAlertsEnabled(player));
            case "verbose":
                return String.valueOf(GrimAPI.INSTANCE.getAlertManager().hasVerboseEnabled(player));
            case "frozen":
                return String.valueOf(GrimAPI.INSTANCE.getFreezeManager().isFrozen(player.getUniqueId()));
            default:
                break;
        }

        GrimPlayer grimPlayer = GrimAPI.INSTANCE.getPlayerDataManager().getPlayer(player.getUniqueId());
        if (grimPlayer == null) return null;

        switch (key) {
            case "ping":
                return String.valueOf(grimPlayer.getTransactionPing());
            case "keepalive_ping":
                return String.valueOf(grimPlayer.getKeepAlivePing());
            case "brand":
                return grimPlayer.getBrand();
            case "client_version":
                return grimPlayer.getVersionName();
            case "bedrock":
                return String.valueOf(grimPlayer.isBedrock());
            case "vl":
                return String.valueOf(getTotalViolations(grimPlayer));
            case "h_sensitivity":
                return String.valueOf((int) Math.round(grimPlayer.getHorizontalSensitivity() * 200));
            case "v_sensitivity":
                return String.valueOf((int) Math.round(grimPlayer.getVerticalSensitivity() * 200));
            case "fast_math":
                return String.valueOf(!grimPlayer.isVanillaMath());
            default:
                break;
        }

        if (key.startsWith("vl_") && key.length() > 3) {
            String targetCheck = key.substring(3);
            return String.valueOf(getCheckViolations(grimPlayer, targetCheck));
        }

        for (Map.Entry<String, Function<GrimUser, String>> entry : GrimAPI.INSTANCE.getExternalAPI().getVariableReplacements().entrySet()) {
            String varKey = entry.getKey().equals("%player%")
                    ? "player"
                    : "player_" + entry.getKey().replace("%", "");
            if (params.equalsIgnoreCase(varKey)) {
                return entry.getValue().apply(grimPlayer);
            }
        }

        return null;
    }

    private static int getTotalViolations(GrimPlayer player) {
        int sum = 0;
        for (AbstractCheck check : player.checkManager.allChecks.values()) {
            sum += (int) check.getViolations();
        }
        return sum;
    }

    private static int getCheckViolations(GrimPlayer player, String targetName) {
        String normalized = normalizeCheckName(targetName);
        if (normalized.isEmpty()) return 0;
        for (AbstractCheck abstractCheck : player.checkManager.allChecks.values()) {
            if (abstractCheck instanceof Check check) {
                if (normalizeCheckName(check.getCheckName()).equals(normalized)
                        || normalizeCheckName(check.getConfigName()).equals(normalized)
                        || normalizeCheckName(check.getDisplayName()).equals(normalized)) {
                    return (int) check.getViolations();
                }
            } else if (abstractCheck.getCheckName() != null
                    && normalizeCheckName(abstractCheck.getCheckName()).equals(normalized)) {
                return (int) abstractCheck.getViolations();
            }
        }
        return 0;
    }

    private static String normalizeCheckName(String name) {
        if (name == null) return "";
        StringBuilder sb = new StringBuilder(name.length());
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (Character.isLetterOrDigit(c)) {
                sb.append(Character.toLowerCase(c));
            }
        }
        return sb.toString();
    }
}
