package dev.gallasmp.chatcore;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.Locale;
import java.util.logging.Level;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;

public final class ChatCorePlugin extends JavaPlugin implements CommandExecutor {
    private MessageManager messageManager;
    private TabManager tabManager;
    private LuckPermsMeta luckPermsMeta;
    private ModerationService moderationService;
    private String storageType;
    private String storageFingerprint;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        saveBundledMessages();
        loadMessages();
        try {
            saveBlockedWords();
            storageType = getStorageType();
            storageFingerprint = storageConfigurationFingerprint();
            moderationService = new ModerationService(this, createModerationStore());
            moderationService.reloadBlockedWords();
        } catch (Exception exception) {
            getLogger().log(Level.SEVERE, "Could not initialize moderation configuration.", exception);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        luckPermsMeta = new LuckPermsMeta(this);
        if (!getServer().getPluginManager().isPluginEnabled("LuckPerms")) {
            getLogger().info("LuckPerms was not found; configured fallback prefixes will be used.");
        }

        tabManager = new TabManager(this);
        getServer().getPluginManager().registerEvents(new ChatListener(this), this);
        getServer().getPluginManager().registerEvents(new JoinLeaveListener(this), this);
        getServer().getPluginManager().registerEvents(tabManager, this);
        getCommand("chatcore").setExecutor(this);
        ModerationCommand moderationCommand = new ModerationCommand(this);
        for (String commandName : new String[]{"mute", "unmute", "report"}) {
            getCommand(commandName).setExecutor(moderationCommand);
            getCommand(commandName).setTabCompleter(moderationCommand);
        }
        tabManager.start();
        moderationService.start();
    }

    @Override
    public void onDisable() {
        if (tabManager != null) {
            tabManager.stop();
        }
        if (moderationService != null) {
            moderationService.close();
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 1 && args[0].equalsIgnoreCase("stats")) {
            if (!sender.hasPermission("chatcore.admin")) {
                messageManager.send(sender, "no-permission");
                return true;
            }
            moderationService.getAnalytics(analytics -> {
                if (analytics == null) {
                    messageManager.send(sender, "storage-unavailable");
                    return;
                }
                messageManager.send(sender, "analytics-summary", Map.of(
                        "messages", Long.toString(analytics.getOrDefault("message_sent", 0L)),
                        "reports", Long.toString(analytics.getOrDefault("report", 0L)),
                        "spam", Long.toString(analytics.getOrDefault("spam_detected", 0L)),
                        "blocked", Long.toString(analytics.getOrDefault("blocked_word", 0L)),
                        "mutes", Long.toString(analytics.getOrDefault("manual_mute", 0L)
                                + analytics.getOrDefault("automatic_mute", 0L))));
            });
            return true;
        }
        if (args.length != 1 || !args[0].equalsIgnoreCase("reload")) {
            messageManager.send(sender, "usage");
            return true;
        }
        if (!sender.hasPermission("chatcore.admin")) {
            messageManager.send(sender, "no-permission");
            return true;
        }

        reloadConfig();
        loadMessages();
        try {
            moderationService.reloadBlockedWords();
        } catch (IOException exception) {
            getLogger().severe("Could not reload blocked_words.txt: " + exception.getMessage());
            messageManager.send(sender, "blocked-words-reload-failed");
            return true;
        }
        boolean storageChanged = !storageFingerprint.equals(storageConfigurationFingerprint());
        tabManager.restart();
        tabManager.updateOnlinePlayers();
        messageManager.send(sender, "reloaded");
        if (storageChanged) {
            messageManager.send(sender, "storage-restart-required");
        }
        return true;
    }

    void loadMessages() {
        String language = getConfig().getString("language", "en").toLowerCase(Locale.ROOT);
        if (!language.equals("en") && !language.equals("fr")) {
            getLogger().warning("Unsupported language '" + language + "'; falling back to English.");
            language = "en";
        }
        messageManager = new MessageManager(this, language);
    }

    void saveBundledMessages() {
        for (String language : new String[]{"en", "fr"}) {
            String fileName = "messages_" + language + ".yml";
            if (!new java.io.File(getDataFolder(), fileName).exists()) {
                saveResource(fileName, false);
            }
        }
    }

    private void saveBlockedWords() {
        if (!new java.io.File(getDataFolder(), "blocked_words.txt").exists()) {
            saveResource("blocked_words.txt", false);
        }
    }

    private ModerationStore createModerationStore() throws IOException {
        if (storageType.equals("json")) {
            String configuredFile = getConfig().getString("storage.json.file", "moderation.json");
            Path dataDirectory = getDataFolder().toPath().toAbsolutePath().normalize();
            Path file = dataDirectory.resolve(configuredFile).normalize();
            if (!file.startsWith(dataDirectory)) {
                throw new IllegalArgumentException("storage.json.file must remain inside the plugin data folder.");
            }
            return new JsonModerationStore(file);
        }
        if (storageType.equals("mariadb")) {
            return new MariaDbModerationStore(this);
        }
        throw new IllegalArgumentException("storage.type must be 'json' or 'mariadb'.");
    }

    private String storageConfigurationFingerprint() {
        var storage = getConfig().getConfigurationSection("storage");
        return storage == null ? "" : storage.getValues(true).toString();
    }

    String getStorageType() {
        return getConfig().getString("storage.type", "json").strip().toLowerCase(Locale.ROOT);
    }

    ModerationService getModerationService() {
        return moderationService;
    }

    MessageManager getMessageManager() {
        return messageManager;
    }

    LuckPermsMeta getLuckPermsMeta() {
        return luckPermsMeta;
    }

    void runOnMainThread(Runnable action) {
        getServer().getScheduler().runTask(this, action);
    }
}
