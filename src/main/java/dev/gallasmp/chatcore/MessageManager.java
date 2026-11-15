package dev.gallasmp.chatcore;

import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

final class MessageManager {
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();

    private final YamlConfiguration messages;

    MessageManager(ChatCorePlugin plugin, String language) {
        File file = new File(plugin.getDataFolder(), "messages_" + language + ".yml");
        messages = YamlConfiguration.loadConfiguration(file);
        try (var stream = plugin.getResource("messages_" + language + ".yml")) {
            if (stream != null) {
                YamlConfiguration defaults = YamlConfiguration.loadConfiguration(
                        new InputStreamReader(stream, StandardCharsets.UTF_8));
                messages.setDefaults(defaults);
            }
        } catch (java.io.IOException exception) {
            throw new IllegalStateException("Could not load bundled messages for " + language + ".", exception);
        }
    }

    void send(CommandSender sender, String key) {
        send(sender, key, Map.of());
    }

    void send(CommandSender sender, String key, Map<String, String> replacements) {
        sender.sendMessage(component("prefix", Map.of()).append(component(key, replacements)));
    }

    String get(String key) {
        return messages.getString(key, key);
    }

    net.kyori.adventure.text.Component component(String key, Map<String, String> replacements) {
        String text = get(key);
        for (Map.Entry<String, String> replacement : replacements.entrySet()) {
            text = text.replace("{" + replacement.getKey() + "}", replacement.getValue());
        }
        return LEGACY.deserialize(text);
    }
}
