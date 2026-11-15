package dev.gallasmp.chatcore;

import java.util.Map;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

final class JoinLeaveListener implements Listener {
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();

    private final ChatCorePlugin plugin;
    private final LuckPermsMeta luckPermsMeta;

    JoinLeaveListener(ChatCorePlugin plugin) {
        this.plugin = plugin;
        luckPermsMeta = plugin.getLuckPermsMeta();
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!plugin.getConfig().getBoolean("join-leave.enabled", true)) {
            return;
        }

        Player player = event.getPlayer();
        boolean firstJoin = !player.hasPlayedBefore();
        String publicMessage = plugin.getConfig().getString(
                firstJoin ? "join-leave.first-join" : "join-leave.join",
                firstJoin
                        ? "&dWelcome {prefix}{player}{suffix} to the server for the first time!"
                        : "&8[&a+&8] &7{prefix}{player}{suffix} &7joined the server.");
        event.joinMessage(component(publicMessage, player));

        String privateMessage = plugin.getConfig().getString(
                firstJoin ? "join-leave.first-join-private" : "join-leave.private-join",
                firstJoin
                        ? "&dWelcome to the server for the first time, {player}!"
                        : "&aWelcome back, {player}!");
        Component privateComponent = component(privateMessage, player);
        if (privateComponent != null) {
            player.sendMessage(privateComponent);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        if (!plugin.getConfig().getBoolean("join-leave.enabled", true)) {
            return;
        }

        Player player = event.getPlayer();
        String publicMessage = plugin.getConfig().getString(
                "join-leave.leave", "&8[&c-&8] &7{prefix}{player}{suffix} &7left the server.");
        event.quitMessage(component(publicMessage, player));
    }

    private Component component(String format, Player player) {
        if (format == null || format.isBlank()) {
            return null;
        }
        String expanded = format
                .replace("{prefix}", luckPermsMeta.prefix(player))
                .replace("{player}", player.getName())
                .replace("{suffix}", luckPermsMeta.suffix(player));
        return LEGACY.deserialize(expanded);
    }
}
