package dev.gallasmp.chatcore;

import java.util.UUID;

record MuteRecord(
        UUID playerUuid,
        String playerName,
        UUID moderatorUuid,
        String moderatorName,
        String reason,
        long mutedAt,
        long expiresAt) {
}
