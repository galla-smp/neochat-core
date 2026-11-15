package dev.gallasmp.chatcore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JsonModerationStoreTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void persistsPlayerMuteReportAndAnalyticsRecords() throws Exception {
        Path file = temporaryDirectory.resolve("moderation.json");
        UUID playerUuid = UUID.randomUUID();
        UUID moderatorUuid = UUID.randomUUID();
        long now = System.currentTimeMillis();
        JsonModerationStore store = new JsonModerationStore(file);
        store.initialize();
        store.savePlayer(new PlayerRecord(playerUuid, "PlayerOne", 6, now));
        store.addMute(new MuteRecord(playerUuid, "PlayerOne", moderatorUuid,
                "Moderator", "Spam", now, now + 60_000));
        store.addReport(new ReportRecord(UUID.randomUUID(), moderatorUuid, "Moderator",
                playerUuid, "PlayerOne", "Repeated messages", now));
        store.recordEvents(Map.of("report", 1L, "spam_detected", 2L), now);

        JsonModerationStore reopened = new JsonModerationStore(file);
        reopened.initialize();

        assertEquals(6, reopened.getPlayer(playerUuid, "PlayerOne").spamScore());
        assertNotNull(reopened.getActiveMute(playerUuid, now));
        assertEquals(1L, reopened.getAnalytics(now).get("report"));
        assertEquals(2L, reopened.getAnalytics(now).get("spam_detected"));
        assertTrue(java.nio.file.Files.readString(file).contains("Repeated messages"));
    }
}
