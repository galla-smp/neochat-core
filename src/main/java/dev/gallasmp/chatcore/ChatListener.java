package dev.gallasmp.chatcore;

import io.papermc.paper.event.player.AsyncChatEvent;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.entity.Player;

final class ChatListener implements Listener {
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();
    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();

    private final ChatCorePlugin plugin;
    private final LuckPermsMeta luckPermsMeta;
    private final Map<UUID, Long> nextMessageAt = new ConcurrentHashMap<>();

    ChatListener(ChatCorePlugin plugin) {
        this.plugin = plugin;
        luckPermsMeta = plugin.getLuckPermsMeta();
    }

    @EventHandler
    public void onChat(AsyncChatEvent event) {
        if (!plugin.getConfig().getBoolean("chat.enabled", true)) {
            return;
        }

        Player player = event.getPlayer();
        long cooldownSeconds = Math.max(0, plugin.getConfig().getLong("chat.cooldown-seconds", 0));
        String bypassPermission = plugin.getConfig().getString(
                "chat.cooldown-bypass-permission", "chatcore.cooldown.bypass");
        if (cooldownSeconds > 0 && !player.hasPermission(bypassPermission)) {
            long now = System.nanoTime();
            AtomicLong remainingNanos = new AtomicLong();
            long cooldownNanos = Math.min(TimeUnit.SECONDS.toNanos(cooldownSeconds), Long.MAX_VALUE / 2);
            nextMessageAt.compute(player.getUniqueId(), (uuid, nextAllowed) -> {
                if (nextAllowed != null && nextAllowed - now > 0) {
                    remainingNanos.set(nextAllowed - now);
                    return nextAllowed;
                }
                return now + cooldownNanos;
            });
            if (remainingNanos.get() > 0) {
                event.setCancelled(true);
                long remainingSeconds = (remainingNanos.get() - 1) / 1_000_000_000L + 1;
                plugin.runOnMainThread(() -> plugin.getMessageManager().send(player, "cooldown",
                        Map.of("seconds", Long.toString(remainingSeconds))));
                return;
            }
        }

        if (!plugin.getModerationService().checkChat(player, PLAIN.serialize(event.message()), event)) {
            return;
        }
        plugin.getModerationService().recordMessage();

        String format = plugin.getConfig().getString(
                "chat.format", "&7[{prefix}{player}{suffix}&7] &f{message}");
        String expanded = format
                .replace("{prefix}", luckPermsMeta.prefix(player))
                .replace("{player}", player.getName())
                .replace("{suffix}", luckPermsMeta.suffix(player));
        Component template = LEGACY.deserialize(expanded);
        event.renderer((source, sourceDisplayName, message, viewer) ->
                template.replaceText(builder -> builder.matchLiteral("{message}").replacement(message)));
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        plugin.getModerationService().loadPlayer(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        nextMessageAt.remove(event.getPlayer().getUniqueId());
        plugin.getModerationService().onQuit(event.getPlayer());
    }
}
