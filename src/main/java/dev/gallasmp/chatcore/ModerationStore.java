package dev.gallasmp.chatcore;

import java.util.Map;
import java.util.UUID;

interface ModerationStore extends AutoCloseable {
    void initialize() throws Exception;

    PlayerRecord getPlayer(UUID uuid, String name) throws Exception;

    void savePlayer(PlayerRecord player) throws Exception;

    MuteRecord getActiveMute(UUID playerUuid, long now) throws Exception;

    void addMute(MuteRecord mute) throws Exception;

    void clearMutes(UUID playerUuid, long now) throws Exception;

    void addReport(ReportRecord report) throws Exception;

    void recordEvents(Map<String, Long> events, long timestamp) throws Exception;

    Map<String, Long> getAnalytics(long since) throws Exception;

    @Override
    void close() throws Exception;
}
