package dev.gallasmp.chatcore;

import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;

public final class ChatCorePlugin extends JavaPlugin implements CommandExecutor {
    private MessageManager messageManager;
    private TabManager tabManager;
    private LuckPermsMeta luckPermsMeta;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        saveBundledMessages();
        loadMessages();

        luckPermsMeta = new LuckPermsMeta(this);
        if (!getServer().getPluginManager().isPluginEnabled("LuckPerms")) {
            getLogger().info("LuckPerms was not found; configured fallback prefixes will be used.");
        }

        tabManager = new TabManager(this);
        getServer().getPluginManager().registerEvents(new ChatListener(this), this);
        getServer().getPluginManager().registerEvents(tabManager, this);
        getCommand("chatcore").setExecutor(this);
        tabManager.start();
    }

    @Override
    public void onDisable() {
        if (tabManager != null) {
            tabManager.stop();
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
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
        tabManager.restart();
        tabManager.updateOnlinePlayers();
        messageManager.send(sender, "reloaded");
        return true;
    }

    void loadMessages() {
        String language = getConfig().getString("language", "en").toLowerCase();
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
