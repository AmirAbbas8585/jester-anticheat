package ac.jester.anticheat.platform.bukkit.initables;

import ac.grim.grimac.api.config.ConfigManager;
import ac.jester.anticheat.GrimAPI;
import ac.jester.anticheat.manager.init.start.StartableInitable;
import ac.jester.anticheat.platform.bukkit.JesterAntiCheatPlugin;
import ac.jester.anticheat.utils.anticheat.Constants;
import io.github.retrooper.packetevents.bstats.bukkit.Metrics;
import io.github.retrooper.packetevents.bstats.charts.AdvancedPie;
import io.github.retrooper.packetevents.bstats.charts.SimplePie;
import org.bukkit.Bukkit;
import org.bukkit.plugin.PluginManager;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

public class BukkitBStats implements StartableInitable {
    private static final String[] TRACKED_INTEGRATIONS = {
            "GSit",
            "ItemsAdder",
            "DeluxeCombat",
            "AuraSkills",
            "WorldGuard",
            "CheckHacks",
            "PlaceholderAPI",
            "ViaVersion"
    };

    @Override
    public void start() {
        try {
            Metrics metrics = new Metrics(JesterAntiCheatPlugin.LOADER, Constants.BSTATS_PLUGIN_ID);

            metrics.addCustomChart(new SimplePie("server_size", () -> {
                int players = Bukkit.getOnlinePlayers().size();
                if (players == 0) return "0";
                if (players <= 5) return "1-5";
                if (players <= 15) return "6-15";
                if (players <= 30) return "16-30";
                if (players <= 50) return "31-50";
                if (players <= 100) return "51-100";
                return "100+";
            }));

            metrics.addCustomChart(new SimplePie("database_type", () -> {
                ConfigManager cfg = GrimAPI.INSTANCE.getConfigManager().getConfig();
                if (cfg == null || !cfg.getBooleanElse("database.enabled", true)) {
                    return "Disabled";
                }
                String type = cfg.getStringElse("database.type", "sqlite").trim().toLowerCase(Locale.ROOT);
                return "mysql".equals(type) ? "MySQL" : "SQLite";
            }));

            metrics.addCustomChart(new SimplePie("discord_webhook", () ->
                    GrimAPI.INSTANCE.getDiscordManager().isDisabled() ? "Disabled" : "Enabled"));

            metrics.addCustomChart(new SimplePie("geyser_bedrock", () -> {
                PluginManager pm = Bukkit.getPluginManager();
                boolean geyser = pm.isPluginEnabled("Geyser-Spigot");
                boolean floodgate = pm.isPluginEnabled("floodgate");
                if (geyser && floodgate) return "Geyser + Floodgate";
                if (geyser) return "Geyser";
                if (floodgate) return "Floodgate";
                return "Java Only";
            }));

            metrics.addCustomChart(new AdvancedPie("active_integrations", () -> {
                PluginManager pm = Bukkit.getPluginManager();
                Map<String, Integer> map = new HashMap<>();
                for (String plugin : TRACKED_INTEGRATIONS) {
                    if (pm.isPluginEnabled(plugin)) {
                        map.put(plugin, 1);
                    }
                }
                if (map.isEmpty()) {
                    map.put("None", 1);
                }
                return map;
            }));
        } catch (Exception ignored) {
        }
    }
}
