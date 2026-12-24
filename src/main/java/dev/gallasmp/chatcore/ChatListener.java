package dev.gallasmp.chatcore;

import io.papermc.paper.event.player.AsyncChatEvent;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.entity.Player;

final class ChatListener implements Listener {
    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();
    private static final MiniMessage MINI_MESSAGE = MiniMessage.miniMessage();
    private static final Pattern COMPACT_GRADIENT = Pattern.compile(
            "<#([0-9A-Fa-f]{6})(?:&([0-9A-FK-ORa-fk-or]))?(.*?)#([0-9A-Fa-f]{6})>");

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
        Component template = deserialize(expanded);
        Component chatMessage = player.hasPermission(plugin.getConfig().getString(
                "chat.color-permission", "chatcore.chat.color"))
                ? deserialize(PLAIN.serialize(event.message()))
                : event.message();
        event.renderer((source, sourceDisplayName, originalMessage, viewer) ->
                template.replaceText(builder -> builder.matchLiteral("{message}").replacement(chatMessage)));
    }

    private Component deserialize(String text) {
        Matcher compactGradient = COMPACT_GRADIENT.matcher(text);
        StringBuffer converted = new StringBuffer();
        while (compactGradient.find()) {
            String formatting = legacyCodeToMiniMessage(compactGradient.group(2));
            String replacement = formatting + "<gradient:#" + compactGradient.group(1)
                    + ":#" + compactGradient.group(4) + ">"
                    + compactGradient.group(3)
                    + "</gradient>";
            compactGradient.appendReplacement(converted, Matcher.quoteReplacement(replacement));
        }
        compactGradient.appendTail(converted);
        text = converted.toString()
                .replaceAll("&#([0-9A-Fa-f]{6})", "<#$1>");

        StringBuilder miniMessage = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char character = text.charAt(i);
            if (character == '&' && i + 1 < text.length()) {
                String tag = legacyCodeToMiniMessage(String.valueOf(text.charAt(i + 1)));
                if (!tag.isEmpty()) {
                    miniMessage.append(tag);
                    i++;
                    continue;
                }
            }
            miniMessage.append(character);
        }
        return MINI_MESSAGE.deserialize(miniMessage.toString());
    }

    private static String legacyCodeToMiniMessage(String code) {
        if (code == null || code.isEmpty()) {
            return "";
        }
        return switch (Character.toLowerCase(code.charAt(0))) {
            case '0' -> "<black>";
            case '1' -> "<dark_blue>";
            case '2' -> "<dark_green>";
            case '3' -> "<dark_aqua>";
            case '4' -> "<dark_red>";
            case '5' -> "<dark_purple>";
            case '6' -> "<gold>";
            case '7' -> "<gray>";
            case '8' -> "<dark_gray>";
            case '9' -> "<blue>";
            case 'a' -> "<green>";
            case 'b' -> "<aqua>";
            case 'c' -> "<red>";
            case 'd' -> "<light_purple>";
            case 'e' -> "<yellow>";
            case 'f' -> "<white>";
            case 'k' -> "<obfuscated>";
            case 'l' -> "<bold>";
            case 'm' -> "<strikethrough>";
            case 'n' -> "<underlined>";
            case 'o' -> "<italic>";
            case 'r' -> "<reset>";
            default -> "";
        };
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
