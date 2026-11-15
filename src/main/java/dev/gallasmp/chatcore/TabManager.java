package dev.gallasmp.chatcore;

import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.scheduler.BukkitTask;

final class TabManager implements Listener {
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();

    private final ChatCorePlugin plugin;
    private final LuckPermsMeta luckPermsMeta;
    private BukkitTask updateTask;

    TabManager(ChatCorePlugin plugin) {
        this.plugin = plugin;
        luckPermsMeta = plugin.getLuckPermsMeta();
    }

    void start() {
        if (!plugin.getConfig().getBoolean("tab.enabled", true)) {
            return;
        }
        long interval = Math.max(1, plugin.getConfig().getLong("tab.update-interval-ticks", 40));
        updateTask = Bukkit.getScheduler().runTaskTimer(plugin, this::updateOnlinePlayers, 1, interval);
    }

    void stop() {
        if (updateTask != null) {
            updateTask.cancel();
            updateTask = null;
        }
    }

    void restart() {
        stop();
        start();
    }

    void updateOnlinePlayers() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            updatePlayer(player);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (plugin.getConfig().getBoolean("tab.enabled", true)) {
            updatePlayer(event.getPlayer());
        }
    }

    private void updatePlayer(Player player) {
        if (!plugin.getConfig().getBoolean("tab.enabled", true)) {
            player.setPlayerListName(null);
            player.sendPlayerListHeaderAndFooter(Component.empty(), Component.empty());
            return;
        }
        String prefix = luckPermsMeta.prefix(player);
        String suffix = luckPermsMeta.suffix(player);
        String nameFormat = plugin.getConfig().getString("tab.name-format", "&7[{prefix}{player}{suffix}&7]");
        String name = expand(nameFormat, player, prefix, suffix);
        player.playerListName(LEGACY.deserialize(name));

        Component header = lines(plugin.getConfig().getStringList("tab.header"), player, prefix, suffix);
        Component footer = lines(plugin.getConfig().getStringList("tab.footer"), player, prefix, suffix);
        player.sendPlayerListHeaderAndFooter(header, footer);
    }

    private Component lines(List<String> lines, Player player, String prefix, String suffix) {
        String text = String.join("\n", lines.stream()
                .map(line -> expand(line, player, prefix, suffix))
                .toList());
        return LEGACY.deserialize(text);
    }

    private String expand(String format, Player player, String prefix, String suffix) {
        return format.replace("{prefix}", prefix)
                .replace("{player}", player.getName())
                .replace("{suffix}", suffix);
    }
}
