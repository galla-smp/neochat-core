package dev.gallasmp.chatcore;

import java.lang.reflect.InvocationTargetException;
import org.bukkit.entity.Player;

final class LuckPermsMeta {
    private final ChatCorePlugin plugin;
    private final PrefixSuffixProvider provider;

    LuckPermsMeta(ChatCorePlugin plugin) {
        this.plugin = plugin;
        if (plugin.getServer().getPluginManager().isPluginEnabled("LuckPerms")) {
            provider = loadProvider(plugin);
        } else {
            provider = null;
        }
    }

    String prefix(Player player) {
        return valueOrFallback(provider == null ? null : provider.prefix(player), true);
    }

    String suffix(Player player) {
        return valueOrFallback(provider == null ? null : provider.suffix(player), false);
    }

    private String valueOrFallback(String value, boolean prefix) {
        if (value != null && !value.isEmpty()) {
            return value;
        }
        String path = prefix ? "chat.fallback-prefix" : "chat.fallback-suffix";
        return plugin.getConfig().getString(path, "");
    }

    private PrefixSuffixProvider loadProvider(ChatCorePlugin plugin) {
        try {
            Class<?> hookClass = Class.forName("dev.gallasmp.chatcore.LuckPermsHook");
            return (PrefixSuffixProvider) hookClass
                    .getDeclaredConstructor(ChatCorePlugin.class)
                    .newInstance(plugin);
        } catch (ClassNotFoundException | NoSuchMethodException | InstantiationException
                 | IllegalAccessException | InvocationTargetException exception) {
            throw new IllegalStateException("LuckPerms is enabled, but its ChatCore integration could not load.",
                    exception);
        }
    }
}
