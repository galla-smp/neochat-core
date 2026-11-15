package dev.gallasmp.chatcore;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

final class ModerationCommand implements CommandExecutor, TabCompleter {
    private static final Pattern DURATION = Pattern.compile("([1-9][0-9]*)([smhd])", Pattern.CASE_INSENSITIVE);
    private static final Pattern DURATION_LIKE = Pattern.compile("[0-9]+[smhd]", Pattern.CASE_INSENSITIVE);
    private static final long MAX_DURATION_MILLIS = Duration.ofDays(3650).toMillis();

    private final ChatCorePlugin plugin;

    ModerationCommand(ChatCorePlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        switch (command.getName().toLowerCase(Locale.ROOT)) {
            case "mute" -> mute(sender, args);
            case "unmute" -> unmute(sender, args);
            case "report" -> report(sender, args);
            default -> {
                return false;
            }
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length != 1 || !(command.getName().equalsIgnoreCase("mute")
                || command.getName().equalsIgnoreCase("unmute")
                || command.getName().equalsIgnoreCase("report"))) {
            return List.of();
        }
        String input = args[0].toLowerCase(Locale.ROOT);
        return Bukkit.getOnlinePlayers().stream()
                .map(Player::getName)
                .filter(name -> name.toLowerCase().startsWith(input))
                .sorted(String.CASE_INSENSITIVE_ORDER)
                .toList();
    }

    private void mute(CommandSender sender, String[] args) {
        if (!sender.hasPermission("chatcore.moderate")) {
            plugin.getMessageManager().send(sender, "no-permission");
            return;
        }
        if (args.length < 1) {
            plugin.getMessageManager().send(sender, "mute-usage");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null) {
            plugin.getMessageManager().send(sender, "player-not-online", Map.of("player", args[0]));
            return;
        }

        String defaultDuration = plugin.getConfig().getString("moderation.manual-mute-duration", "10m");
        long durationMillis;
        int reasonStart;
        if (args.length > 1 && (args[1].equalsIgnoreCase("permanent")
                || args[1].equalsIgnoreCase("perm") || DURATION_LIKE.matcher(args[1]).matches())) {
            try {
                durationMillis = parseDuration(args[1]);
            } catch (IllegalArgumentException exception) {
                plugin.getMessageManager().send(sender, "invalid-duration");
                return;
            }
            reasonStart = 2;
        } else {
            try {
                durationMillis = parseDuration(defaultDuration);
            } catch (IllegalArgumentException exception) {
                plugin.getLogger().warning("Invalid moderation.manual-mute-duration; using 10 minutes.");
                durationMillis = Duration.ofMinutes(10).toMillis();
            }
            reasonStart = 1;
        }
        String reason = args.length > reasonStart
                ? String.join(" ", java.util.Arrays.copyOfRange(args, reasonStart, args.length))
                : "No reason specified";
        long muteDuration = durationMillis;
        plugin.getModerationService().mute(target, sender, muteDuration, reason, success -> {
            if (success) {
                plugin.getMessageManager().send(sender, "mute-success",
                        Map.of("player", target.getName(), "duration", durationLabel(muteDuration)));
            } else {
                plugin.getMessageManager().send(sender, "storage-unavailable");
            }
        });
    }

    private void unmute(CommandSender sender, String[] args) {
        if (!sender.hasPermission("chatcore.moderate")) {
            plugin.getMessageManager().send(sender, "no-permission");
            return;
        }
        if (args.length != 1) {
            plugin.getMessageManager().send(sender, "unmute-usage");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null) {
            plugin.getMessageManager().send(sender, "player-not-online", Map.of("player", args[0]));
            return;
        }
        plugin.getModerationService().unmute(target, sender, success -> plugin.getMessageManager().send(
                sender, success ? "unmute-success" : "storage-unavailable",
                success ? Map.of("player", target.getName()) : Map.of()));
    }

    private void report(CommandSender sender, String[] args) {
        if (!(sender instanceof Player reporter)) {
            plugin.getMessageManager().send(sender, "players-only");
            return;
        }
        if (!sender.hasPermission("chatcore.report")) {
            plugin.getMessageManager().send(sender, "no-permission");
            return;
        }
        if (args.length < 2) {
            plugin.getMessageManager().send(sender, "report-usage");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null) {
            plugin.getMessageManager().send(sender, "player-not-online", Map.of("player", args[0]));
            return;
        }
        if (target.equals(reporter)) {
            plugin.getMessageManager().send(sender, "report-self");
            return;
        }
        String reason = String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length)).strip();
        if (reason.length() > 500) {
            plugin.getMessageManager().send(sender, "report-too-long");
            return;
        }
        plugin.getModerationService().report(reporter, target, reason, success ->
                plugin.getMessageManager().send(reporter, success ? "report-sent" : "storage-unavailable"));
    }

    private static long parseDuration(String input) {
        if (input.equalsIgnoreCase("permanent") || input.equalsIgnoreCase("perm")) {
            return 0;
        }
        Matcher matcher = DURATION.matcher(input);
        if (!matcher.matches()) {
            throw new IllegalArgumentException("Expected duration such as 30s, 10m, 2h, or 1d.");
        }
        long amount;
        try {
            amount = Long.parseLong(matcher.group(1));
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("Duration is out of range.", exception);
        }
        long multiplier = switch (matcher.group(2).toLowerCase()) {
            case "s" -> 1_000L;
            case "m" -> Duration.ofMinutes(1).toMillis();
            case "h" -> Duration.ofHours(1).toMillis();
            case "d" -> Duration.ofDays(1).toMillis();
            default -> throw new IllegalArgumentException("Unsupported duration unit.");
        };
        if (amount > MAX_DURATION_MILLIS / multiplier) {
            throw new IllegalArgumentException("Duration exceeds 10 years.");
        }
        return amount * multiplier;
    }

    private static String durationLabel(long durationMillis) {
        if (durationMillis == 0) {
            return "permanent";
        }
        long seconds = durationMillis / 1000;
        if (seconds % 86400 == 0) {
            return seconds / 86400 + "d";
        }
        if (seconds % 3600 == 0) {
            return seconds / 3600 + "h";
        }
        if (seconds % 60 == 0) {
            return seconds / 60 + "m";
        }
        return seconds + "s";
    }
}
