package dev.gallasmp.chatcore;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

final class JsonModerationStore implements ModerationStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path file;
    private Data data = new Data();

    JsonModerationStore(Path file) {
        this.file = file;
    }

    @Override
    public synchronized void initialize() throws IOException {
        Files.createDirectories(file.getParent());
        if (Files.exists(file)) {
            try (var reader = Files.newBufferedReader(file)) {
                Data loaded = GSON.fromJson(reader, Data.class);
                if (loaded == null) {
                    throw new IOException("JSON storage file is empty: " + file.getFileName());
                }
                data = loaded;
                data.normalize();
            } catch (RuntimeException exception) {
                throw new IOException("Could not parse JSON storage file: " + file.getFileName(), exception);
            }
        } else {
            save();
        }
    }

    @Override
    public synchronized PlayerRecord getPlayer(UUID uuid, String name) {
        PlayerRecord player = data.players.get(uuid.toString());
        return player == null ? new PlayerRecord(uuid, name, 0, System.currentTimeMillis()) : player;
    }

    @Override
    public synchronized void savePlayer(PlayerRecord player) throws IOException {
        data.players.put(player.uuid().toString(), player);
        save();
    }

    @Override
    public synchronized MuteRecord getActiveMute(UUID playerUuid, long now) {
        return data.mutes.stream()
                .filter(mute -> mute.playerUuid().equals(playerUuid))
                .filter(mute -> mute.expiresAt() == 0 || mute.expiresAt() > now)
                .max((first, second) -> Long.compare(first.mutedAt(), second.mutedAt()))
                .orElse(null);
    }

    @Override
    public synchronized void addMute(MuteRecord mute) throws IOException {
        data.mutes.add(mute);
        save();
    }

    @Override
    public synchronized void clearMutes(UUID playerUuid, long now) throws IOException {
        data.mutes.replaceAll(mute -> mute.playerUuid().equals(playerUuid)
                && (mute.expiresAt() == 0 || mute.expiresAt() > now)
                ? new MuteRecord(mute.playerUuid(), mute.playerName(), mute.moderatorUuid(),
                        mute.moderatorName(), mute.reason(), mute.mutedAt(), now)
                : mute);
        save();
    }

    @Override
    public synchronized void addReport(ReportRecord report) throws IOException {
        data.reports.add(report);
        save();
    }

    @Override
    public synchronized void recordEvents(Map<String, Long> events, long timestamp) throws IOException {
        String date = LocalDate.ofInstant(Instant.ofEpochMilli(timestamp), ZoneOffset.UTC).toString();
        events.forEach((event, count) -> data.analytics.merge(date + ":" + event, count, Long::sum));
        save();
    }

    @Override
    public synchronized Map<String, Long> getAnalytics(long since) {
        LocalDate firstDate = LocalDate.ofInstant(Instant.ofEpochMilli(since), ZoneOffset.UTC);
        Map<String, Long> result = new HashMap<>();
        data.analytics.forEach((key, count) -> {
            int separator = key.indexOf(':');
            if (separator > 0 && !LocalDate.parse(key.substring(0, separator)).isBefore(firstDate)) {
                result.merge(key.substring(separator + 1), count, Long::sum);
            }
        });
        return Map.copyOf(result);
    }

    @Override
    public void close() {
    }

    private void save() throws IOException {
        Path temporaryFile = file.resolveSibling(file.getFileName() + ".tmp");
        try (var writer = Files.newBufferedWriter(temporaryFile)) {
            GSON.toJson(data, writer);
        }
        try {
            Files.move(temporaryFile, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException exception) {
            Files.move(temporaryFile, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static final class Data {
        private Map<String, PlayerRecord> players = new HashMap<>();
        private ArrayList<MuteRecord> mutes = new ArrayList<>();
        private ArrayList<ReportRecord> reports = new ArrayList<>();
        private Map<String, Long> analytics = new HashMap<>();

        private void normalize() {
            if (players == null) {
                players = new HashMap<>();
            }
            if (mutes == null) {
                mutes = new ArrayList<>();
            }
            if (reports == null) {
                reports = new ArrayList<>();
            }
            if (analytics == null) {
                analytics = new HashMap<>();
            }
        }
    }
}
