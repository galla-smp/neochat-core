package dev.gallasmp.chatcore;

import java.util.UUID;

record ReportRecord(
        UUID id,
        UUID reporterUuid,
        String reporterName,
        UUID targetUuid,
        String targetName,
        String reason,
        long createdAt) {
}
