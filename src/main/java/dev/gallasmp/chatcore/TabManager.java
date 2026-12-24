package dev.gallasmp.chatcore;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.scheduler.BukkitTask;

final class TabManager implements Listener {
    private static final MiniMessage MINI_MESSAGE = MiniMessage.miniMessage();
    private static final Pattern COMPACT_GRADIENT = Pattern.compile(
            "<#([0-9A-Fa-f]{6})(?:&([0-9A-FK-ORa-fk-or]))?(.*?)#([0-9A-Fa-f]{6})>");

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
        player.playerListName(deserialize(name));

        Component header = lines(plugin.getConfig().getStringList("tab.header"), player, prefix, suffix);
        Component footer = lines(plugin.getConfig().getStringList("tab.footer"), player, prefix, suffix);
        player.sendPlayerListHeaderAndFooter(header, footer);
    }

    private Component lines(List<String> lines, Player player, String prefix, String suffix) {
        String text = String.join("\n", lines.stream()
                .map(line -> expand(line, player, prefix, suffix))
                .toList());
        return deserialize(text);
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
                .replaceAll("&#([0-9A-Fa-f]{6})", "<#$1>")
                .replaceAll("<#([0-9A-Fa-f]{6})>", "<#$1>");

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

    private String expand(String format, Player player, String prefix, String suffix) {
        return format.replace("{prefix}", prefix)
                .replace("{player}", player.getName())
                .replace("{suffix}", suffix);
    }
}
