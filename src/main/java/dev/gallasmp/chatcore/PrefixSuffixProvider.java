package dev.gallasmp.chatcore;

import org.bukkit.entity.Player;

interface PrefixSuffixProvider {
    String prefix(Player player);

    String suffix(Player player);
}
