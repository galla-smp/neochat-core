package dev.gallasmp.chatcore;

import com.google.gson.JsonObject;
import com.google.gson.Gson;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import io.papermc.paper.event.player.AsyncChatEvent;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.scheduler.BukkitTask;

final class ModerationService {
    private static final Gson GSON = new Gson();
    private static final int MAX_REASON_LENGTH = 500;

    private final ChatCorePlugin plugin;
    private final ModerationStore store;
    private final ExecutorService storageExecutor;
    private final HttpClient httpClient;
    private final Map<UUID, PlayerModerationState> playerStates = new ConcurrentHashMap<>();
    private final Map<UUID, SpamTracker> spamTrackers = new ConcurrentHashMap<>();
    private final Map<String, AtomicLong> pendingAnalytics = new ConcurrentHashMap<>();
    private volatile List<BlockedWord> blockedWords = List.of();
    private volatile boolean storageReady;
    private BukkitTask analyticsTask;

    ModerationService(ChatCorePlugin plugin, ModerationStore store) {
        this.plugin = plugin;
        this.store = store;
        storageExecutor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "ChatCore-storage");
            thread.setDaemon(true);
            return thread;
        });
        httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    void start() {
        storageExecutor.execute(() -> {
            try {
                store.initialize();
                storageReady = true;
                plugin.getLogger().info("Moderation storage initialized (" + plugin.getStorageType() + ").");
                runOnMainThread(() -> {
                    analyticsTask = Bukkit.getScheduler().runTaskTimerAsynchronously(
                            plugin, this::flushAnalytics, 1200, 1200);
                    Bukkit.getOnlinePlayers().forEach(this::loadPlayer);
                });
            } catch (Exception exception) {
                logStorageFailure("initialize storage", exception);
                runOnMainThread(() -> Bukkit.getPluginManager().disablePlugin(plugin));
            }
        });
    }

    void loadPlayer(Player player) {
        UUID uuid = player.getUniqueId();
        PlayerModerationState existing = playerStates.get(uuid);
        if (existing != null) {
            return;
        }
        playerStates.put(uuid, PlayerModerationState.loading());
        String playerName = player.getName();
        executeStorage("load player moderation data", () -> {
            PlayerRecord record = store.getPlayer(uuid, playerName);
            MuteRecord mute = store.getActiveMute(uuid, System.currentTimeMillis());
            runOnMainThread(() -> {
                if (player.isOnline()) {
                    playerStates.put(uuid, new PlayerModerationState(true, clampScore(record.spamScore()), mute));
                }
            });
        }, exception -> notifyPlayer(player, "storage-unavailable", Map.of()));
    }

    boolean checkChat(Player player, String message, AsyncChatEvent event) {
        if (!storageReady) {
            event.setCancelled(true);
            notifyPlayer(player, "storage-loading", Map.of());
            return false;
        }

        PlayerModerationState state = playerStates.get(player.getUniqueId());
        if (state == null || !state.loaded()) {
            event.setCancelled(true);
            loadPlayer(player);
            notifyPlayer(player, "storage-loading", Map.of());
            return false;
        }

        String bypassPermission = plugin.getConfig().getString(
                "moderation.bypass-permission", "chatcore.moderation.bypass");
        if (player.hasPermission(bypassPermission)) {
            return true;
        }

        MuteRecord mute = state.mute();
        if (mute != null && (mute.expiresAt() == 0 || mute.expiresAt() > System.currentTimeMillis())) {
            event.setCancelled(true);
            notifyPlayer(player, "muted", Map.of("reason", mute.reason()));
            return false;
        }
        if (mute != null) {
            playerStates.replace(player.getUniqueId(), state,
                    new PlayerModerationState(true, state.spamScore(), null));
        }

        BlockedWord blocked = findBlockedWord(message);
        if (blocked != null) {
            event.setCancelled(true);
            notifyPlayer(player, "blocked-word", Map.of());
            plugin.getLogger().info("Blocked message from " + player.getName()
                    + " due to configured word: " + blocked.word());
            recordEvent("blocked_word");
            int scoreIncrease = Math.max(0, plugin.getConfig().getInt(
                    "moderation.blocked-words-score-increase", 0));
            if (scoreIncrease > 0) {
                increaseScore(player, scoreIncrease, "blocked word");
            }
            return false;
        }

        if (isSpam(player, message)) {
            event.setCancelled(true);
            increaseScore(player, Math.max(1, plugin.getConfig().getInt(
                    "moderation.antispam.score-increase", 1)), "anti-spam");
            recordEvent("spam_detected");
            return false;
        }
        return true;
    }

    void recordMessage() {
        recordEvent("message_sent");
    }

    void onQuit(Player player) {
        UUID uuid = player.getUniqueId();
        playerStates.remove(uuid);
        spamTrackers.remove(uuid);
    }

    void mute(Player target, CommandSender moderator, long durationMillis, String reason, Consumer<Boolean> completion) {
        if (!storageReady || !isPlayerLoaded(target)) {
            completion.accept(false);
            return;
        }
        long now = System.currentTimeMillis();
        long expiresAt = durationMillis == 0 ? 0 : now + durationMillis;
        UUID moderatorUuid = moderator instanceof Player player ? player.getUniqueId() : null;
        MuteRecord mute = new MuteRecord(target.getUniqueId(), target.getName(), moderatorUuid,
                moderator.getName(), truncate(reason, MAX_REASON_LENGTH), now, expiresAt);
        playerStates.compute(target.getUniqueId(), (uuid, state) ->
                new PlayerModerationState(true, state.spamScore(), mute));
        notifyPlayer(target, "muted", Map.of("reason", mute.reason()));
        plugin.getLogger().info("Player " + target.getName() + " was muted by " + moderator.getName()
                + " for " + durationLabel(durationMillis) + ". Reason: " + mute.reason());
        executeStorage("save mute", () -> {
            store.addMute(mute);
            recordEvent("manual_mute");
            runOnMainThread(() -> completion.accept(true));
        }, exception -> runOnMainThread(() -> completion.accept(false)));
    }

    void unmute(Player target, CommandSender moderator, Consumer<Boolean> completion) {
        if (!storageReady || !isPlayerLoaded(target)) {
            completion.accept(false);
            return;
        }
        long now = System.currentTimeMillis();
        plugin.getLogger().info("Player " + target.getName() + " was unmuted by " + moderator.getName() + ".");
        executeStorage("clear mutes", () -> {
            store.clearMutes(target.getUniqueId(), now);
            recordEvent("unmute");
            playerStates.compute(target.getUniqueId(), (uuid, state) ->
                    new PlayerModerationState(true, state.spamScore(), null));
            runOnMainThread(() -> completion.accept(true));
        }, exception -> runOnMainThread(() -> completion.accept(false)));
    }

    void report(Player reporter, Player target, String reason, Consumer<Boolean> completion) {
        if (!storageReady) {
            completion.accept(false);
            return;
        }
        long now = System.currentTimeMillis();
        ReportRecord report = new ReportRecord(UUID.randomUUID(), reporter.getUniqueId(), reporter.getName(),
                target.getUniqueId(), target.getName(), truncate(reason, MAX_REASON_LENGTH), now);
        plugin.getLogger().info("Report received: " + reporter.getName() + " reported "
                + target.getName() + ". Reason: " + report.reason());
        notifyReportReceivers(report);
        executeStorage("save report", () -> {
            store.addReport(report);
            recordEvent("report");
            runOnMainThread(() -> completion.accept(true));
            sendWebhook(report);
        }, exception -> runOnMainThread(() -> completion.accept(false)));
    }

    void getAnalytics(Consumer<Map<String, Long>> completion) {
        if (!storageReady) {
            completion.accept(null);
            return;
        }
        long since = System.currentTimeMillis() - Duration.ofDays(30).toMillis();
        flushAnalytics();
        executeStorage("read analytics", () -> {
            Map<String, Long> analytics = store.getAnalytics(since);
            runOnMainThread(() -> completion.accept(analytics));
        }, exception -> runOnMainThread(() -> completion.accept(null)));
    }

    boolean isPlayerLoaded(Player player) {
        PlayerModerationState state = playerStates.get(player.getUniqueId());
        return state != null && state.loaded();
    }

    void reloadBlockedWords() throws java.io.IOException {
        var path = plugin.getDataFolder().toPath().resolve("blocked_words.txt");
        List<BlockedWord> loaded = new ArrayList<>();
        int lineNumber = 0;
        for (String line : java.nio.file.Files.readAllLines(path, java.nio.charset.StandardCharsets.UTF_8)) {
            lineNumber++;
            String word = line.strip();
            if (word.isEmpty() || word.startsWith("#")) {
                continue;
            }
            try {
                loaded.add(new BlockedWord(word, Pattern.compile(
                        "(?<![\\p{L}\\p{N}_])" + Pattern.quote(word) + "(?![\\p{L}\\p{N}_])",
                        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE)));
            } catch (RuntimeException exception) {
                throw new java.io.IOException("Invalid blocked word at line " + lineNumber, exception);
            }
        }
        blockedWords = List.copyOf(loaded);
        plugin.getLogger().info("Loaded " + loaded.size() + " blocked word(s).");
    }

    void close() {
        if (analyticsTask != null) {
            analyticsTask.cancel();
            analyticsTask = null;
        }
        flushAnalytics();
        storageExecutor.shutdown();
        try {
            if (!storageExecutor.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS)) {
                storageExecutor.shutdownNow();
            }
            store.close();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            storageExecutor.shutdownNow();
            plugin.getLogger().log(Level.WARNING, "Interrupted while closing moderation storage.", exception);
        } catch (Exception exception) {
            plugin.getLogger().log(Level.SEVERE, "Could not close moderation storage.", exception);
        }
    }

    private boolean isSpam(Player player, String message) {
        FileConfiguration config = plugin.getConfig();
        if (!config.getBoolean("moderation.antispam.enabled", true)) {
            return false;
        }
        long windowMillis = secondsToMillis(config.getLong("moderation.antispam.window-seconds", 10));
        long duplicateWindowMillis = secondsToMillis(
                config.getLong("moderation.antispam.duplicate-window-seconds", 15));
        int maxMessages = Math.max(1, config.getInt("moderation.antispam.max-messages-per-window", 5));
        int duplicateThreshold = Math.max(2, config.getInt("moderation.antispam.duplicate-count", 3));
        SpamTracker tracker = spamTrackers.computeIfAbsent(player.getUniqueId(), unused -> new SpamTracker());
        return tracker.isSpam(message, System.currentTimeMillis(), windowMillis, maxMessages,
                duplicateWindowMillis, duplicateThreshold);
    }

    private void increaseScore(Player player, int increase, String source) {
        AtomicReference<MuteRecord> automaticMute = new AtomicReference<>();
        long now = System.currentTimeMillis();
        int threshold = Math.max(1, Math.min(10,
                plugin.getConfig().getInt("moderation.antispam.auto-mute-score", 7)));
        int durationMinutes = Math.max(1, Math.min(5_256_000,
                plugin.getConfig().getInt("moderation.antispam.auto-mute-duration-minutes", 10)));
        PlayerModerationState updated = playerStates.compute(player.getUniqueId(), (uuid, state) -> {
            if (state == null || !state.loaded()) {
                return state;
            }
            int score = clampScore((long) state.spamScore() + increase);
            MuteRecord currentMute = state.mute();
            boolean alreadyMuted = currentMute != null
                    && (currentMute.expiresAt() == 0 || currentMute.expiresAt() > now);
            if (score >= threshold && !alreadyMuted) {
                long expiresAt = now + Duration.ofMinutes(durationMinutes).toMillis();
                automaticMute.set(new MuteRecord(uuid, player.getName(), null, "ChatCore",
                        "Automatic mute: spam score " + score + "/10", now, expiresAt));
                currentMute = automaticMute.get();
            }
            return new PlayerModerationState(true, score, currentMute);
        });
        if (updated == null || !updated.loaded()) {
            return;
        }

        PlayerRecord playerRecord = new PlayerRecord(player.getUniqueId(), player.getName(),
                updated.spamScore(), now);
        plugin.getLogger().info("Spam score for " + player.getName() + " increased to "
                + updated.spamScore() + "/10 (" + source + ").");
        executeStorage("save spam score", () -> store.savePlayer(playerRecord));
        notifyPlayer(player, "spam-warning", Map.of("score", Integer.toString(updated.spamScore())));

        MuteRecord mute = automaticMute.get();
        if (mute != null) {
            plugin.getLogger().warning("Automatically muted " + player.getName() + " for "
                    + durationLabel(Duration.ofMinutes(durationMinutes).toMillis())
                    + " after reaching spam score " + updated.spamScore() + "/10.");
            executeStorage("save automatic mute", () -> {
                store.addMute(mute);
                recordEvent("automatic_mute");
            });
            notifyPlayer(player, "auto-muted", Map.of("minutes", Integer.toString(durationMinutes)));
        }
    }

    private BlockedWord findBlockedWord(String message) {
        for (BlockedWord blockedWord : blockedWords) {
            if (blockedWord.pattern().matcher(message).find()) {
                return blockedWord;
            }
        }
        return null;
    }

    private void recordEvent(String event) {
        pendingAnalytics.computeIfAbsent(event, unused -> new AtomicLong()).incrementAndGet();
    }

    private void flushAnalytics() {
        if (!storageReady) {
            return;
        }
        Map<String, Long> events = new java.util.HashMap<>();
        pendingAnalytics.forEach((event, count) -> {
            long value = count.getAndSet(0);
            if (value > 0) {
                events.put(event, value);
            }
        });
        if (!events.isEmpty()) {
            long now = System.currentTimeMillis();
            executeStorage("save analytics", () -> store.recordEvents(events, now), exception ->
                    events.forEach((event, count) ->
                            pendingAnalytics.computeIfAbsent(event, unused -> new AtomicLong()).addAndGet(count)));
        }
    }

    private void notifyReportReceivers(ReportRecord report) {
        runOnMainThread(() -> {
            for (Player admin : Bukkit.getOnlinePlayers()) {
                if (admin.hasPermission("chatcore.report.receive")) {
                    plugin.getMessageManager().send(admin, "report-notification",
                            Map.of("reporter", report.reporterName(), "player", report.targetName(),
                                    "reason", report.reason()));
                }
            }
        });
    }

    private void sendWebhook(ReportRecord report) {
        if (!plugin.getConfig().getBoolean("moderation.report.webhook.enabled", false)) {
            return;
        }
        String rawUrl = plugin.getConfig().getString("moderation.report.webhook.url", "").strip();
        URI uri;
        try {
            uri = URI.create(rawUrl);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) {
                throw new IllegalArgumentException("Webhook URL must use HTTPS and include a host.");
            }
        } catch (RuntimeException exception) {
            plugin.getLogger().warning(
                    "Report webhook is enabled but its URL is invalid; configure a valid HTTPS URL.");
            return;
        }

        JsonObject payload = new JsonObject();
        payload.addProperty("content", "Player report: " + report.reporterName() + " reported "
                + report.targetName() + ". Reason: " + report.reason());
        JsonObject allowedMentions = new JsonObject();
        allowedMentions.add("parse", new com.google.gson.JsonArray());
        payload.add("allowed_mentions", allowedMentions);
        try {
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json; charset=utf-8")
                    .POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(payload)))
                    .build();
            httpClient.sendAsync(request, HttpResponse.BodyHandlers.discarding())
                    .whenComplete((response, failure) -> {
                        if (failure != null) {
                            plugin.getLogger().warning("Could not deliver report webhook ("
                                    + failure.getClass().getSimpleName() + ").");
                        } else if (response.statusCode() < 200 || response.statusCode() >= 300) {
                            plugin.getLogger().warning("Report webhook returned HTTP " + response.statusCode() + ".");
                        } else {
                            plugin.getLogger().info("Report webhook delivered successfully.");
                        }
                    });
        } catch (RuntimeException exception) {
            plugin.getLogger().warning("Could not create the report webhook request ("
                    + exception.getClass().getSimpleName() + ").");
        }
    }

    private void executeStorage(String operation, StorageAction action) {
        executeStorage(operation, action, exception -> { });
    }

    private void executeStorage(String operation, StorageAction action, Consumer<Exception> onFailure) {
        storageExecutor.execute(() -> {
            if (!storageReady) {
                onFailure.accept(new IllegalStateException("Moderation storage is not ready."));
                return;
            }
            try {
                action.run();
            } catch (Exception exception) {
                logStorageFailure(operation, exception);
                onFailure.accept(exception);
            }
        });
    }

    private void logStorageFailure(String operation, Exception exception) {
        plugin.getLogger().log(Level.SEVERE, "Failed to " + operation + ".", exception);
    }

    private void notifyPlayer(Player player, String key, Map<String, String> replacements) {
        runOnMainThread(() -> {
            if (player.isOnline()) {
                plugin.getMessageManager().send(player, key, replacements);
            }
        });
    }

    private void runOnMainThread(Runnable action) {
        if (Bukkit.isPrimaryThread()) {
            action.run();
        } else {
            plugin.runOnMainThread(action);
        }
    }

    private static int clampScore(long score) {
        return (int) Math.max(0, Math.min(10, score));
    }

    private static long secondsToMillis(long seconds) {
        long boundedSeconds = Math.max(1, Math.min(seconds, Long.MAX_VALUE / 1000));
        return boundedSeconds * 1000;
    }

    private static String truncate(String value, int maximumLength) {
        return value.length() <= maximumLength ? value : value.substring(0, maximumLength);
    }

    private static String durationLabel(long durationMillis) {
        if (durationMillis == 0) {
            return "permanently";
        }
        long seconds = durationMillis / 1000;
        if (seconds % 3600 == 0) {
            return seconds / 3600 + "h";
        }
        if (seconds % 60 == 0) {
            return seconds / 60 + "m";
        }
        return seconds + "s";
    }

    private record BlockedWord(String word, Pattern pattern) {
    }

    @FunctionalInterface
    private interface StorageAction {
        void run() throws Exception;
    }
}
