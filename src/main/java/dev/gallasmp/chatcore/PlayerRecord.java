package dev.gallasmp.chatcore;

import java.util.UUID;

record PlayerRecord(UUID uuid, String name, int spamScore, long updatedAt) {
}
