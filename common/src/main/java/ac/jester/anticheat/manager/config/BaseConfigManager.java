package ac.jester.anticheat.manager.config;

import ac.grim.grimac.api.config.ConfigManager;
import ac.jester.anticheat.utils.anticheat.LogUtil;
import lombok.Getter;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

public class BaseConfigManager {
    private final List<Pattern> ignoredClientPatterns = new ArrayList<>();
    @Getter
    private ConfigManager config = null;
    @Getter
    private boolean printAlertsToConsole = false;
    @Getter
    private String prefix = "&#d4a373ᴊᴇꜱᴛᴇʀ &#5a6270»";
    @Getter
    private String webhookNotEnabled;
    @Getter
    private String webhookTestMessage;
    @Getter
    private String webhookTestSucceeded;
    @Getter
    private String webhookTestFailed;
    @Getter
    private String disconnectTimeout;
    @Getter
    private String disconnectClosed;
    @Getter
    private String disconnectPacketError;
    @Getter
    private String disconnectBlacklistedForge;
    @Getter
    private boolean blockBlacklistedForgeClients;

    @Getter
    private boolean disablePongCancelling;

    public void load(ConfigManager config) {
        this.config = config;

        int configuredMaxTransactionTime = config.getIntElse("max-transaction-time", 60);
        if (configuredMaxTransactionTime > 180 || configuredMaxTransactionTime < 1) {
            LogUtil.warn("Detected invalid max-transaction-time! This setting is clamped between 1 and 180 to prevent issues. Attempting to disable or set this too high can result in memory usage issues.");
        }

        ignoredClientPatterns.clear();
        List<String> ignoredClients = config.getStringList("client-brand.ignored-clients");
        if (ignoredClients != null) {
            for (String string : ignoredClients) {
                try {
                    ignoredClientPatterns.add(Pattern.compile(string));
                } catch (PatternSyntaxException e) {
                    LogUtil.warn("Detected invalid regex in client-brand.ignored-clients, skipping \"" + string + "\": " + e.getDescription());
                }
            }
        }

        printAlertsToConsole = config.getBooleanElse("alerts.print-to-console", true);
        prefix = config.getStringElse("prefix", "&#d4a373ᴊᴇꜱᴛᴇʀ &#5a6270»");

        webhookNotEnabled = config.getStringElse("webhook-not-enabled", "%prefix% <color:#e07a7a>Discord webhooks are not enabled.</color>");
        webhookTestMessage = config.getStringElse("webhook-test-message", "Jester AntiCheat webhook test");
        webhookTestSucceeded = config.getStringElse("webhook-test-succeeded", "%prefix% <color:#86c79a>Discord webhook test succeeded.</color>");
        webhookTestFailed = config.getStringElse("webhook-test-failed", "%prefix% <color:#e07a7a>Discord webhook test failed. See console for details.</color>");

        disconnectTimeout = config.getStringElse("disconnect.timeout", "<lang:disconnect.timeout>");
        disconnectClosed = config.getStringElse("disconnect.closed", "<lang:disconnect.timeout>");
        disconnectPacketError = config.getStringElse("disconnect.error", "<red>An error occurred whilst processing packets. Please contact the administrators.");
        blockBlacklistedForgeClients = config.getBooleanElse("client-brand.disconnect-blacklisted-forge-versions", true);
        disconnectBlacklistedForge = config.getStringElse("disconnect.blacklisted-forge",
                "<red>Your forge version is blacklisted due to inbuilt reach hacks.<newline><gold>Versions affected: 1.18.2-1.19.3<newline><newline><red>Please see https://github.com/MinecraftForge/MinecraftForge/issues/9309.");

        disablePongCancelling = config.getBooleanElse("disable-pong-cancelling", false);
    }

    public void start() {
    }

    public boolean isIgnoredClient(String brand) {
        for (Pattern pattern : ignoredClientPatterns) {
            if (pattern.matcher(brand).find()) return true;
        }
        return false;
    }
}
