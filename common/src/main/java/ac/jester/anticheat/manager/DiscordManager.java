package ac.jester.anticheat.manager;

import ac.grim.grimac.api.GrimUser;
import ac.grim.grimac.api.config.ConfigManager;
import ac.jester.anticheat.GrimAPI;
import ac.jester.anticheat.manager.init.ReloadableInitable;
import ac.jester.anticheat.manager.init.start.StartableInitable;
import ac.jester.anticheat.player.GrimPlayer;
import ac.jester.anticheat.utils.anticheat.LogUtil;
import ac.jester.anticheat.utils.anticheat.MessageUtil;
import ac.jester.anticheat.utils.data.Pair;
import ac.jester.anticheat.utils.data.webhook.discord.CompiledDiscordTemplate;
import ac.jester.anticheat.utils.data.webhook.discord.Embed;
import ac.jester.anticheat.utils.data.webhook.discord.EmbedAuthor;
import ac.jester.anticheat.utils.data.webhook.discord.EmbedField;
import ac.jester.anticheat.utils.data.webhook.discord.EmbedFooter;
import ac.jester.anticheat.utils.data.webhook.discord.WebhookMessage;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.awt.*;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Pattern;

public class DiscordManager implements StartableInitable, ReloadableInitable {
    private static final Predicate<String> WEBHOOK_REGEX = Pattern.compile("^https://(?:canary\\.|ptb\\.)?discord\\.com/api(?:/v\\d+)?/webhooks/\\d+/[\\w-]+(\\?thread_id=\\d+)?$").asMatchPredicate();
    private static final Predicate<String> HTTPS_URL_REGEX = Pattern.compile("^https://[^/\\s]+/\\S+$").asMatchPredicate();
    private static final Pattern URL_PATTERN = Pattern.compile("^https?://(?:www\\.)?[-a-z0-9@:%._+~#=]{1,256}\\.[a-z0-9()]{1,6}\\b[-a-z0-9()@:%_+.~#?&/=]*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern COLOR_CODES = Pattern.compile("(?i)(?:§x(?:§[0-9a-f]){6}|&#[0-9a-f]{6}|[§&][0-9a-fk-or])");
    private static final Pattern ROLE_ID_PATTERN = Pattern.compile("^\\d{15,22}$");

    private static final String DEFAULT_AVATAR_URL = "https://cdn.discordapp.com/icons/1473310043238568089/8564e0a33089ba53a7b08ab7a06fd260.png?size=4096";

    private static final Duration timeout = Duration.ofSeconds(15);
    private static final HttpClient client = HttpClient.newBuilder().connectTimeout(timeout).build();
    private static final ConcurrentLinkedDeque<Pair<HttpRequest, CompletableFuture<Boolean>>> requests = new ConcurrentLinkedDeque<>();
    private static final AtomicBoolean taskStarted = new AtomicBoolean();
    private static final AtomicBoolean sending = new AtomicBoolean();
    private static volatile long rateLimitedUntil;
    private static final int MAX_QUEUED = 200;

    private final Map<String, Long> lastAlertSent = new ConcurrentHashMap<>();

    private URI url;
    private URI punishmentUrl;

    private String serverName = "";
    private @Nullable String webhookUsername;
    private @Nullable String webhookAvatarUrl;
    private String embedStyle = "fields";
    private String embedTitle = "⚠ %player% failed %check%";
    private int embedColor = 0xC19A6B;
    private boolean showPlayerHead = true;
    private boolean includeTimestamp = true;
    private boolean includeVerbose = true;
    private char backtickReplacement = '\u02CB';
    private @Nullable String embedImageUrl;
    private @Nullable String embedThumbnailUrl;
    private @Nullable String embedFooterUrl;
    private String embedFooterText = "Jester AntiCheat v%jester_version%";
    private CompiledDiscordTemplate compiledContent;

    private boolean alertsEnabled = true;
    private int alertMinVl = 1;
    private long alertCooldownMs = 3000L;
    private boolean dynamicColors = true;
    private int colorLow = 0xC19A6B;
    private int colorMedium = 0xF59E0B;
    private int colorHigh = 0xEF4444;
    private Set<String> ignoredChecks = Collections.emptySet();

    private boolean punishmentsEnabled = true;
    private String punishmentTitle = "🔨 Punishment — %player%";
    private int punishmentColor = 0xDC2626;
    private @Nullable String punishmentMentionRoleId;

    private static @Nullable String validatedConfigURL(String configPath, @Nullable String defaultURL) {
        String raw = GrimAPI.INSTANCE.getConfigManager().getConfig().getStringElse(configPath, defaultURL == null ? "" : defaultURL);
        if (raw == null || raw.isBlank()) return null;
        if (URL_PATTERN.matcher(raw).matches()) {
            return raw;
        } else {
            LogUtil.warn("Invalid embed url for config path " + configPath + ": " + raw);
            return defaultURL;
        }
    }

    private static @Nullable URI parseWebhookUri(String raw, boolean strictValidation, String label) {
        if (raw == null || raw.isBlank()) return null;
        try {
            if (strictValidation) {
                if (!WEBHOOK_REGEX.test(raw)) {
                    LogUtil.error("Discord " + label + " webhook URL does not match expected format"
                            + " (https://discord.com/api/webhooks/<id>/<token>): " + raw);
                    LogUtil.error("If you are using a proxy or custom endpoint,"
                            + " set 'disable-webhook-validation: true' in discord.yml.");
                    return null;
                }
                return new URI(raw);
            } else {
                if (!HTTPS_URL_REGEX.test(raw)) {
                    LogUtil.error("Discord " + label + " webhook URL is not a valid HTTPS URL: " + raw);
                    return null;
                }
                LogUtil.info("Webhook validation disabled — using custom " + label + " endpoint: "
                        + raw.substring(0, Math.min(raw.length(), 40)) + "...");
                return new URI(raw);
            }
        } catch (Exception e) {
            LogUtil.error("Invalid Discord " + label + " webhook URI: " + raw, e);
            return null;
        }
    }

    private static int parseColor(String raw, int fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        String trimmed = raw.trim();
        if (!trimmed.startsWith("#")) trimmed = "#" + trimmed;
        try {
            return Color.decode(trimmed).getRGB() & 0xFFFFFF;
        } catch (NumberFormatException e) {
            LogUtil.warn("Discord embed color is invalid: " + raw);
            return fallback;
        }
    }

    @Override
    public void start() {
        reload();
    }

    @Override
    public void reload() {
        try {
            ConfigManager config = GrimAPI.INSTANCE.getConfigManager().getConfig();
            lastAlertSent.clear();

            if (!config.getBooleanElse("enabled", false)) {
                url = null;
                punishmentUrl = null;
                return;
            }

            boolean strictValidation = !config.getBooleanElse("disable-webhook-validation", false);
            url = parseWebhookUri(config.getStringElse("webhook", ""), strictValidation, "main");

            String customPunishWebhook = config.getStringElse("punishment-webhook.webhook", "");
            if (customPunishWebhook != null && !customPunishWebhook.isBlank()) {
                punishmentUrl = parseWebhookUri(customPunishWebhook, strictValidation, "punishment");
            } else {
                punishmentUrl = url;
            }

            serverName = config.getStringElse("server-name", "").trim();
            String rawUser = config.getStringElse("webhook-username", "Jester AntiCheat").trim();
            webhookUsername = rawUser.isEmpty() ? null : truncate(rawUser, 80);
            webhookAvatarUrl = validatedConfigURL("webhook-avatar-url", DEFAULT_AVATAR_URL);

            embedStyle = config.getStringElse("embed-style", "fields").trim().toLowerCase(Locale.ROOT);
            embedImageUrl = validatedConfigURL("embed-image-url", null);
            embedThumbnailUrl = validatedConfigURL("embed-thumbnail-url", "https://crafthead.net/helm/%player%");
            embedFooterUrl = validatedConfigURL("embed-footer-url", null);
            embedFooterText = config.getStringElse("embed-footer-text", "Jester AntiCheat v%jester_version%");
            embedTitle = config.getStringElse("embed-title", "⚠ %player% failed %check%");
            embedColor = parseColor(config.getStringElse("embed-color", "#C19A6B"), 0xC19A6B);

            showPlayerHead = config.getBooleanElse("show-player-head", true);
            includeTimestamp = config.getBooleanElse("include-timestamp", true);
            includeVerbose = config.getBooleanElse("include-verbose", true);
            String btReplace = config.getStringElse("backtick-replacement-char", "\u02CB");
            backtickReplacement = btReplace.isEmpty() ? '\u02CB' : btReplace.charAt(0);

            alertsEnabled = config.getBooleanElse("alert-webhook.enabled", true);
            alertMinVl = Math.max(1, config.getIntElse("alert-webhook.min-vl", 1));
            alertCooldownMs = Math.max(0L, config.getLongElse("alert-webhook.cooldown-ms", 3000L));
            dynamicColors = config.getBooleanElse("alert-webhook.dynamic-colors", true);
            colorLow = parseColor(config.getStringElse("alert-webhook.color-low", "#C19A6B"), embedColor);
            colorMedium = parseColor(config.getStringElse("alert-webhook.color-medium", "#F59E0B"), 0xF59E0B);
            colorHigh = parseColor(config.getStringElse("alert-webhook.color-high", "#EF4444"), 0xEF4444);

            List<String> rawIgnored = config.getStringList("alert-webhook.ignored-checks");
            if (rawIgnored != null && !rawIgnored.isEmpty()) {
                Set<String> set = new HashSet<>();
                for (String name : rawIgnored) {
                    if (name != null && !name.isBlank()) {
                        set.add(normalizeCheckKey(name));
                    }
                }
                ignoredChecks = set;
            } else {
                ignoredChecks = Collections.emptySet();
            }

            punishmentsEnabled = config.getBooleanElse("punishment-webhook.enabled", true);
            punishmentTitle = config.getStringElse("punishment-webhook.embed-title", "🔨 Punishment — %player%");
            punishmentColor = parseColor(config.getStringElse("punishment-webhook.embed-color", "#DC2626"), 0xDC2626);
            String roleId = config.getStringElse("punishment-webhook.mention-role-id", "").trim();
            punishmentMentionRoleId = ROLE_ID_PATTERN.matcher(roleId).matches() ? roleId : null;

            StringBuilder sb = new StringBuilder();
            for (String line : config.getStringListElse("violation-content", getDefaultContents())) {
                sb.append(line).append("\n");
            }
            compiledContent = CompiledDiscordTemplate.compile(sb.toString());
        } catch (Exception e) {
            LogUtil.error("Failed to load Discord webhook configuration", e);
        }
    }

    @Contract(value = " -> new", pure = true)
    private @NotNull @Unmodifiable List<@NotNull String> getDefaultContents() {
        return List.of(
                "**Player**: `%player%`",
                "**Check**: %check% (%violations%/%max_violations%)",
                "**Client Version**: %version%",
                "**Brand**: `%brand%`",
                "**Ping**: %ping%ms",
                "**TPS**: %tps%"
        );
    }

    public void sendAlert(@NotNull GrimPlayer player, String verbose, String checkName, int violations) {
        sendAlert(player, verbose, checkName, violations, 20);
    }

    public void sendAlert(@NotNull GrimPlayer player, String verbose, String checkName, int violations, int maxViolations) {
        if (url == null || !alertsEnabled) {
            return;
        }
        if (violations < alertMinVl) {
            return;
        }
        if (!ignoredChecks.isEmpty() && ignoredChecks.contains(normalizeCheckKey(checkName))) {
            return;
        }

        if (alertCooldownMs > 0L && player.uuid != null) {
            long now = System.currentTimeMillis();
            String key = player.uuid + ":" + checkName;
            Long previous = lastAlertSent.get(key);
            if (previous != null && now - previous < alertCooldownMs) {
                return;
            }
            lastAlertSent.put(key, now);
            if (lastAlertSent.size() > 256) {
                long cutoff = now - Math.max(alertCooldownMs, 10_000L);
                lastAlertSent.entrySet().removeIf(e -> e.getValue() < cutoff);
            }
        }

        int effectiveMaxVl = Math.max(1, maxViolations);
        int accentColor = resolveSeverityColor(violations, effectiveMaxVl);
        String vlBar = buildVlBar(violations, effectiveMaxVl);

        String title = truncate(replaceBasicPlaceholders(embedTitle, player, checkName, violations, effectiveMaxVl, vlBar), Embed.MAX_TITLE_LENGTH);
        String cleanVerbose = stripFormatting(verbose);

        Embed embed;
        if ("compact".equals(embedStyle) && compiledContent != null) {
            Map<String, String> statics = new HashMap<>(GrimAPI.INSTANCE.getExternalAPI().getStaticReplacements());
            statics.put("%check%", checkName);
            statics.put("%violations%", Integer.toString(violations));
            statics.put("%max_violations%", Integer.toString(effectiveMaxVl));
            statics.put("%vl_bar%", vlBar);
            statics.put("%server%", serverName);

            Map<String, Function<GrimUser, String>> dynamics = GrimAPI.INSTANCE.getExternalAPI().getVariableReplacements();
            String content = compiledContent.render(player, statics, dynamics, backtickReplacement);

            embed = new Embed(truncate(content, Embed.MAX_DESCRIPTION_LENGTH))
                    .color(accentColor)
                    .title(title);

            if (!cleanVerbose.isEmpty() && includeVerbose) {
                embed.addFields(new EmbedField("Verbose", codeBlock(cleanVerbose, 980), false));
            }
        } else {
            String platformBadge = player.isBedrock() ? "Bedrock" : "Java";
            String safeName = sanitizeInline(player.user.getName());
            String safeBrand = sanitizeInline(player.getBrand());
            String safeVersion = sanitizeInline(player.getVersionName());
            String tpsStr = String.format(Locale.US, "%.1f", GrimAPI.INSTANCE.getPlatformServer().getTPS());
            String locationStr = formatLocation(player);
            String gamemodeStr = formatGamemode(player);

            String summary = "`" + vlBar + "`  **" + violations + " / " + effectiveMaxVl + " VL**";
            embed = new Embed(summary)
                    .color(accentColor)
                    .author(new EmbedAuthor(buildAuthorLabel()))
                    .title(title);

            embed.addFields(
                    new EmbedField("Player", "`" + safeName + "` (" + platformBadge + ")", true),
                    new EmbedField("Check", "`" + sanitizeInline(checkName) + "`", true),
                    new EmbedField("Client", "`" + safeVersion + "` · `" + truncate(safeBrand, 48) + "`", true),
                    new EmbedField("Connection", "Ping: `" + player.getTransactionPing() + "ms` · TPS: `" + tpsStr + "`", true),
                    new EmbedField("Location", "`" + locationStr + "`", true),
                    new EmbedField("Gamemode", "`" + gamemodeStr + "`", true)
            );

            if (!cleanVerbose.isEmpty() && includeVerbose) {
                embed.addFields(new EmbedField("Details", codeBlock(cleanVerbose, 980), false));
            }
        }

        applyCommonDecoration(embed, player);
        sendWebhookMessage(url, new WebhookMessage().addEmbeds(embed));
    }

    public void sendPunishment(@NotNull GrimPlayer player, String checkName, int violations,
                               int maxViolations, int peakPing, String verbose, String executedCommand) {
        if (punishmentUrl == null || !punishmentsEnabled) {
            return;
        }

        int effectiveMaxVl = Math.max(1, maxViolations);
        String vlBar = buildVlBar(violations, effectiveMaxVl);
        String title = truncate(replaceBasicPlaceholders(punishmentTitle, player, checkName, violations, effectiveMaxVl, vlBar), Embed.MAX_TITLE_LENGTH);

        String platformBadge = player.isBedrock() ? "Bedrock" : "Java";
        String safeName = sanitizeInline(player.user.getName());
        String safeBrand = sanitizeInline(player.getBrand());
        String safeVersion = sanitizeInline(player.getVersionName());
        String tpsStr = String.format(Locale.US, "%.1f", GrimAPI.INSTANCE.getPlatformServer().getTPS());
        String locationStr = formatLocation(player);
        String gamemodeStr = formatGamemode(player);
        String cleanCommand = stripFormatting(executedCommand);
        String cleanVerbose = stripFormatting(verbose);

        String summary = "`" + vlBar + "`  **" + violations + " / " + effectiveMaxVl + " VL** · Threshold reached";
        Embed embed = new Embed(summary)
                .color(punishmentColor)
                .author(new EmbedAuthor(buildAuthorLabel()))
                .title(title);

        embed.addFields(
                new EmbedField("Player", "`" + safeName + "` (" + platformBadge + ")", true),
                new EmbedField("Check", "`" + sanitizeInline(checkName) + "`", true),
                new EmbedField("Client", "`" + safeVersion + "` · `" + truncate(safeBrand, 48) + "`", true),
                new EmbedField("Connection", "Peak Ping: `" + peakPing + "ms` · TPS: `" + tpsStr + "`", true),
                new EmbedField("Location", "`" + locationStr + "`", true),
                new EmbedField("Gamemode", "`" + gamemodeStr + "`", true)
        );

        if (!cleanCommand.isEmpty()) {
            embed.addFields(new EmbedField("Action Executed", codeBlock(cleanCommand, 980), false));
        }
        if (!cleanVerbose.isEmpty() && includeVerbose) {
            embed.addFields(new EmbedField("Details", codeBlock(cleanVerbose, 980), false));
        }

        applyCommonDecoration(embed, player);

        WebhookMessage message = new WebhookMessage().addEmbeds(embed);
        if (punishmentMentionRoleId != null) {
            message.content("<@&" + punishmentMentionRoleId + ">");
        }
        sendWebhookMessage(punishmentUrl, message);
    }

    public CompletableFuture<Boolean> sendTestWebhook() {
        if (isDisabled()) {
            return CompletableFuture.completedFuture(false);
        }

        String version = GrimAPI.INSTANCE.getExternalAPI().getGrimVersion();
        String tpsStr = String.format(Locale.US, "%.2f", GrimAPI.INSTANCE.getPlatformServer().getTPS());
        int tracked = GrimAPI.INSTANCE.getPlayerDataManager().size();

        Embed embed = new Embed("Jester AntiCheat successfully delivered a test webhook.")
                .color(0x22C55E)
                .author(new EmbedAuthor(buildAuthorLabel()))
                .title("✅ Webhook Connected")
                .addFields(
                        new EmbedField("Version", "`v" + version + "`", true),
                        new EmbedField("Server", "`" + (serverName.isEmpty() ? "Default" : sanitizeInline(serverName)) + "`", true),
                        new EmbedField("TPS", "`" + tpsStr + "`", true),
                        new EmbedField("Tracked Players", "`" + tracked + "`", true),
                        new EmbedField("Alerts", alertsEnabled && url != null ? "`Enabled`" : "`Disabled`", true),
                        new EmbedField("Punishments", punishmentsEnabled && punishmentUrl != null ? "`Enabled`" : "`Disabled`", true)
                )
                .footer(new EmbedFooter(buildFooterText(null), embedFooterUrl));

        if (includeTimestamp) embed.timestamp(Instant.now());

        WebhookMessage msg = new WebhookMessage().addEmbeds(embed);

        URI primary = url != null ? url : punishmentUrl;
        CompletableFuture<Boolean> primaryFuture = sendWebhookMessage(primary, msg);

        if (url != null && punishmentUrl != null && !url.equals(punishmentUrl)) {
            CompletableFuture<Boolean> punishFuture = sendWebhookMessage(punishmentUrl, msg);
            return primaryFuture.thenCombine(punishFuture, (a, b) -> Boolean.TRUE.equals(a) && Boolean.TRUE.equals(b));
        }
        return primaryFuture;
    }

    public CompletableFuture<Boolean> sendWebhookMessage(WebhookMessage message) {
        return sendWebhookMessage(url, message);
    }

    private CompletableFuture<Boolean> sendWebhookMessage(@Nullable URI target, WebhookMessage message) {
        if (target == null) return CompletableFuture.completedFuture(false);

        if (message.username() == null && webhookUsername != null) {
            message.username(webhookUsername);
        }
        if (message.avatar() == null && webhookAvatarUrl != null) {
            message.avatar(webhookAvatarUrl);
        }

        HttpRequest request = HttpRequest.newBuilder()
                .uri(target)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(message.toJson().toString()))
                .timeout(timeout)
                .build();

        CompletableFuture<Boolean> future = new CompletableFuture<>();

        while (requests.size() >= MAX_QUEUED) {
            Pair<HttpRequest, CompletableFuture<Boolean>> dropped = requests.pollFirst();
            if (dropped != null) dropped.second().complete(false);
        }
        requests.add(new Pair<>(request, future));

        if (!taskStarted.getAndSet(true)) {
            GrimAPI.INSTANCE.getScheduler().getAsyncScheduler().runAtFixedRate(GrimAPI.INSTANCE.getGrimPlugin(), DiscordManager::tick, 0, 1);
        }

        return future;
    }

    public boolean isDisabled() {
        return url == null && punishmentUrl == null;
    }

    private void applyCommonDecoration(Embed embed, GrimPlayer player) {
        if (embedImageUrl != null) {
            embed.imageURL(MessageUtil.replacePlaceholders(player, embedImageUrl, false));
        }
        if (showPlayerHead && embedThumbnailUrl != null) {
            embed.thumbnailURL(MessageUtil.replacePlaceholders(player, embedThumbnailUrl, false));
        }
        embed.footer(new EmbedFooter(
                buildFooterText(player),
                MessageUtil.replacePlaceholders(player, embedFooterUrl, false)
        ));
        if (includeTimestamp) embed.timestamp(Instant.now());
    }

    private String buildAuthorLabel() {
        return serverName.isEmpty() ? "Jester AntiCheat" : "Jester AntiCheat • " + serverName;
    }

    private String buildFooterText(@Nullable GrimPlayer player) {
        String base = player != null
                ? MessageUtil.replacePlaceholders(player, embedFooterText, false)
                : embedFooterText.replace("%jester_version%", GrimAPI.INSTANCE.getExternalAPI().getGrimVersion());
        if (base == null || base.isBlank()) {
            base = "Jester AntiCheat v" + GrimAPI.INSTANCE.getExternalAPI().getGrimVersion();
        }
        if (!serverName.isEmpty() && !base.contains(serverName)) {
            base = base + " • " + serverName;
        }
        return base;
    }

    private int resolveSeverityColor(int violations, int maxViolations) {
        if (!dynamicColors) return embedColor;
        double ratio = (double) violations / Math.max(1, maxViolations);
        if (ratio >= 0.85) return colorHigh;
        if (ratio >= 0.50) return colorMedium;
        return colorLow;
    }

    private static String buildVlBar(int violations, int maxViolations) {
        int total = 10;
        int filled = (int) Math.round(Math.min(1.0, Math.max(0.0, (double) violations / Math.max(1, maxViolations))) * total);
        if (violations > 0 && filled == 0) filled = 1;
        return "▰".repeat(filled) + "▱".repeat(total - filled);
    }

    private String replaceBasicPlaceholders(String template, GrimPlayer player, String checkName,
                                            int violations, int maxViolations, String vlBar) {
        String resolved = template
                .replace("%player%", player.user.getName())
                .replace("%check%", checkName)
                .replace("%violations%", Integer.toString(violations))
                .replace("%max_violations%", Integer.toString(maxViolations))
                .replace("%vl_bar%", vlBar)
                .replace("%ping%", Integer.toString(player.getTransactionPing()))
                .replace("%version%", player.getVersionName())
                .replace("%brand%", player.getBrand())
                .replace("%server%", serverName);
        return resolved.replace('`', backtickReplacement);
    }

    private String sanitizeInline(@Nullable String text) {
        if (text == null || text.isEmpty()) return "unknown";
        return stripFormatting(text).replace('`', backtickReplacement).replace('\n', ' ').replace('\r', ' ').trim();
    }

    private String codeBlock(String text, int maxLen) {
        String safe = text.replace('`', backtickReplacement).trim();
        return "```\n" + truncate(safe, maxLen) + "\n```";
    }

    private static String stripFormatting(@Nullable String text) {
        if (text == null || text.isEmpty()) return "";
        return COLOR_CODES.matcher(text).replaceAll("").trim();
    }

    private static String truncate(String text, int maxLen) {
        if (text == null) return "";
        if (text.length() <= maxLen) return text;
        return text.substring(0, Math.max(0, maxLen - 1)) + "…";
    }

    private static String formatLocation(GrimPlayer player) {
        String world = player.worldName;
        if ((world == null || world.isBlank()) && player.platformPlayer != null && player.platformPlayer.getWorld() != null) {
            world = player.platformPlayer.getWorld().getName();
        }
        if (world == null || world.isBlank()) world = "world";
        return String.format(Locale.US, "%s (%d, %d, %d)",
                world, (int) Math.floor(player.x), (int) Math.floor(player.y), (int) Math.floor(player.z));
    }

    private static String formatGamemode(GrimPlayer player) {
        if (player.gamemode == null) return "Unknown";
        String raw = player.gamemode.name().toLowerCase(Locale.ROOT);
        return Character.toUpperCase(raw.charAt(0)) + raw.substring(1);
    }

    private static String normalizeCheckKey(String name) {
        StringBuilder sb = new StringBuilder(name.length());
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (Character.isLetterOrDigit(c)) {
                sb.append(Character.toLowerCase(c));
            }
        }
        return sb.toString();
    }

    private static void tick() {
        Pair<HttpRequest, CompletableFuture<Boolean>> pair = requests.peek();
        if (pair != null && rateLimitedUntil < System.currentTimeMillis() && !sending.getAndSet(true)) {
            HttpRequest request = pair.first();
            client.sendAsync(request, HttpResponse.BodyHandlers.ofString()).whenComplete((response, throwable) -> {
                if (throwable != null) {
                    requests.remove(pair);
                    rateLimitedUntil = System.currentTimeMillis() + 5000;
                    sending.set(false);
                    LogUtil.error("Exception caught while sending a Discord webhook alert", throwable);
                    pair.second().complete(false);
                    return;
                }

                if (response != null && response.statusCode() == 429) {
                    long waitUntil = System.currentTimeMillis() + 2000;
                    try {
                        var retry = response.headers().firstValue("Retry-After");
                        if (retry.isPresent()) {
                            waitUntil = System.currentTimeMillis() + (long) (Double.parseDouble(retry.get()) * 1000) + 100;
                        } else {
                            var reset = response.headers().firstValue("X-RateLimit-Reset");
                            if (reset.isPresent()) waitUntil = (long) (Double.parseDouble(reset.get()) * 1000) + 100;
                        }
                    } catch (RuntimeException ignored) {
                    }
                    rateLimitedUntil = Math.max(waitUntil, rateLimitedUntil);
                    sending.set(false);
                    return;
                }

                requests.remove(pair);
                sending.set(false);

                if (response != null && response.statusCode() >= 400) {
                    LogUtil.error("Encountered status code " + response.statusCode() + " with body " + response.body() + " and headers " + response.headers().map() + " while sending a Discord webhook alert.");
                    pair.second().complete(false);
                } else {
                    pair.second().complete(true);
                }
            });
        }
    }
}
