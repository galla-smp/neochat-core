package dev.gallasmp.chatcore;

import net.luckperms.api.LuckPerms;
import net.luckperms.api.model.user.User;
import net.luckperms.api.query.QueryOptions;
import org.bukkit.entity.Player;
import org.bukkit.plugin.RegisteredServiceProvider;

final class LuckPermsHook implements PrefixSuffixProvider {
    private final LuckPerms luckPerms;

    LuckPermsHook(ChatCorePlugin plugin) {
        RegisteredServiceProvider<LuckPerms> provider =
                plugin.getServer().getServicesManager().getRegistration(LuckPerms.class);
        if (provider == null) {
            throw new IllegalStateException("LuckPerms is enabled but its API service is unavailable.");
        }
        luckPerms = provider.getProvider();
    }

    @Override
    public String prefix(Player player) {
        return meta(player, true);
    }

    @Override
    public String suffix(Player player) {
        return meta(player, false);
    }

    private String meta(Player player, boolean prefix) {
        User user = luckPerms.getUserManager().getUser(player.getUniqueId());
        if (user == null) {
            return "";
        }

        QueryOptions options = luckPerms.getContextManager().getQueryOptions(player);
        String value = prefix
                ? user.getCachedData().getMetaData(options).getPrefix()
                : user.getCachedData().getMetaData(options).getSuffix();
        return value == null ? "" : value.replace('§', '&');
    }
}
