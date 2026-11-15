package dev.gallasmp.chatcore;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.bukkit.configuration.file.FileConfiguration;

final class MariaDbModerationStore implements ModerationStore {
    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z][A-Za-z0-9_]{0,63}");

    private final ChatCorePlugin plugin;
    private final String url;
    private final String username;
    private final String password;
    private final String playersTable;
    private final String mutesTable;
    private final String reportsTable;
    private final String analyticsTable;
    private final String playerUuidColumn;
    private final String playerNameColumn;
    private final String spamScoreColumn;
    private final String updatedAtColumn;
    private boolean updatedAtIsTimestamp;

    MariaDbModerationStore(ChatCorePlugin plugin) {
        this.plugin = plugin;
        FileConfiguration config = plugin.getConfig();
        String host = config.getString("storage.mariadb.host", "localhost");
        int port = config.getInt("storage.mariadb.port", 3306);
        String database = config.getString("storage.mariadb.database", "chatcore");
        if (database == null || !IDENTIFIER.matcher(database).matches()) {
            throw new IllegalArgumentException("Invalid MariaDB database name.");
        }
        boolean useSsl = config.getBoolean("storage.mariadb.use-ssl", false);
        url = "jdbc:mariadb://" + host + ":" + port + "/" + database + "?sslMode="
                + (useSsl ? "verify-full" : "disable");
        username = config.getString("storage.mariadb.username", "chatcore");
        password = config.getString("storage.mariadb.password", "");
        playersTable = identifier(config.getString("storage.tables.players", "players"));
        mutesTable = identifier(config.getString("storage.tables.mutes", "chatcore_mutes"));
        reportsTable = identifier(config.getString("storage.tables.reports", "chatcore_reports"));
        analyticsTable = identifier(config.getString("storage.tables.analytics", "chatcore_analytics"));
        playerUuidColumn = identifier(config.getString("storage.columns.player-uuid", "uuid"));
        playerNameColumn = identifier(config.getString("storage.columns.player-name", "name"));
        spamScoreColumn = identifier(config.getString("storage.columns.spam-score", "spam_score"));
        updatedAtColumn = identifier(config.getString("storage.columns.updated-at", "updated_at"));
        requireDistinct("table", playersTable, mutesTable, reportsTable, analyticsTable);
        requireDistinct("player column", playerUuidColumn, playerNameColumn, spamScoreColumn, updatedAtColumn);
    }

    @Override
    public void initialize() throws Exception {
        Class.forName("org.mariadb.jdbc.Driver", true, plugin.getClass().getClassLoader());
        try (Connection connection = connect(); Statement statement = connection.createStatement()) {
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + playersTable + " ("
                    + playerUuidColumn + " CHAR(36) NOT NULL PRIMARY KEY,"
                    + playerNameColumn + " VARCHAR(16) NOT NULL DEFAULT '',"
                    + spamScoreColumn + " TINYINT UNSIGNED NOT NULL DEFAULT 0,"
                    + updatedAtColumn + " BIGINT NOT NULL DEFAULT 0)");
            statement.executeUpdate("ALTER TABLE " + playersTable + " ADD COLUMN IF NOT EXISTS "
                    + playerNameColumn + " VARCHAR(16) NOT NULL DEFAULT ''");
            statement.executeUpdate("ALTER TABLE " + playersTable + " ADD COLUMN IF NOT EXISTS "
                    + spamScoreColumn + " TINYINT UNSIGNED NOT NULL DEFAULT 0");
            statement.executeUpdate("ALTER TABLE " + playersTable + " ADD COLUMN IF NOT EXISTS "
                    + updatedAtColumn + " BIGINT NOT NULL DEFAULT 0");
            try (ResultSet ignored = statement.executeQuery(
                    "SELECT " + playerUuidColumn + " FROM " + playersTable + " LIMIT 0")) {
                if (ignored.next()) {
                    throw new SQLException("Unexpected result while validating the player UUID column.");
                }
            }
            try (ResultSet updatedAtMetadata = statement.executeQuery(
                    "SELECT " + updatedAtColumn + " FROM " + playersTable + " LIMIT 0")) {
                int columnType = updatedAtMetadata.getMetaData().getColumnType(1);
                updatedAtIsTimestamp = switch (columnType) {
                    case Types.TIMESTAMP, Types.TIMESTAMP_WITH_TIMEZONE -> true;
                    case Types.BIGINT, Types.NUMERIC, Types.DECIMAL -> false;
                    default -> throw new SQLException("Unsupported type for player updated-at column: "
                            + updatedAtMetadata.getMetaData().getColumnTypeName(1)
                            + ". Use TIMESTAMP, DATETIME, or BIGINT.");
                };
            }
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + mutesTable + " ("
                    + "id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,"
                    + "player_uuid CHAR(36) NOT NULL,"
                    + "player_name VARCHAR(16) NOT NULL,"
                    + "moderator_uuid CHAR(36) NULL,"
                    + "moderator_name VARCHAR(64) NOT NULL,"
                    + "reason TEXT NOT NULL,"
                    + "muted_at BIGINT NOT NULL,"
                    + "expires_at BIGINT NOT NULL,"
                    + "INDEX idx_player_expiry (player_uuid, expires_at))");
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + reportsTable + " ("
                    + "id CHAR(36) NOT NULL PRIMARY KEY,"
                    + "reporter_uuid CHAR(36) NOT NULL,"
                    + "reporter_name VARCHAR(16) NOT NULL,"
                    + "target_uuid CHAR(36) NOT NULL,"
                    + "target_name VARCHAR(16) NOT NULL,"
                    + "reason TEXT NOT NULL,"
                    + "created_at BIGINT NOT NULL)");
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + analyticsTable + " ("
                    + "id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,"
                    + "event_type VARCHAR(64) NOT NULL,"
                    + "event_date DATE NOT NULL,"
                    + "event_count BIGINT UNSIGNED NOT NULL DEFAULT 0,"
                    + "UNIQUE KEY idx_event_date (event_type, event_date))");
        }
    }

    @Override
    public PlayerRecord getPlayer(UUID uuid, String name) throws SQLException {
        String sql = "SELECT " + playerNameColumn + " AS player_name, "
                + spamScoreColumn + " AS spam_score, " + updatedAtColumn
                + " AS updated_at FROM " + playersTable + " WHERE " + playerUuidColumn + " = ?";
        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, uuid.toString());
            try (ResultSet result = statement.executeQuery()) {
                if (result.next()) {
                    String storedName = result.getString("player_name");
                    return new PlayerRecord(uuid, storedName == null || storedName.isBlank() ? name : storedName,
                            Math.min(10, result.getInt("spam_score")),
                            readUpdatedAt(result, 3, updatedAtIsTimestamp));
                }
            }
        }
        return new PlayerRecord(uuid, name, 0, System.currentTimeMillis());
    }

    @Override
    public void savePlayer(PlayerRecord player) throws SQLException {
        String updateSql = "UPDATE " + playersTable + " SET " + playerNameColumn + " = ?, "
                + spamScoreColumn + " = ?, " + updatedAtColumn + " = ? WHERE " + playerUuidColumn + " = ?";
        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(updateSql)) {
            statement.setString(1, player.name());
            statement.setInt(2, player.spamScore());
            bindUpdatedAt(statement, 3, player.updatedAt(), updatedAtIsTimestamp);
            statement.setString(4, player.uuid().toString());
            if (statement.executeUpdate() > 0) {
                return;
            }
        }
        String existenceSql = "SELECT 1 FROM " + playersTable + " WHERE " + playerUuidColumn + " = ? LIMIT 1";
        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(existenceSql)) {
            statement.setString(1, player.uuid().toString());
            try (ResultSet result = statement.executeQuery()) {
                if (result.next()) {
                    return;
                }
            }
        }
        String insertSql = "INSERT INTO " + playersTable + " (" + playerUuidColumn + ", "
                + playerNameColumn + ", " + spamScoreColumn + ", " + updatedAtColumn + ") VALUES (?, ?, ?, ?)";
        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(insertSql)) {
            statement.setString(1, player.uuid().toString());
            statement.setString(2, player.name());
            statement.setInt(3, player.spamScore());
            bindUpdatedAt(statement, 4, player.updatedAt(), updatedAtIsTimestamp);
            statement.executeUpdate();
        }
    }

    @Override
    public MuteRecord getActiveMute(UUID playerUuid, long now) throws SQLException {
        String sql = "SELECT player_uuid, player_name, moderator_uuid, moderator_name, reason, muted_at, expires_at "
                + "FROM " + mutesTable + " WHERE player_uuid = ? AND (expires_at = 0 OR expires_at > ?) "
                + "ORDER BY muted_at DESC LIMIT 1";
        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, playerUuid.toString());
            statement.setLong(2, now);
            try (ResultSet result = statement.executeQuery()) {
                if (result.next()) {
                    String moderator = result.getString("moderator_uuid");
                    return new MuteRecord(UUID.fromString(result.getString("player_uuid")),
                            result.getString("player_name"),
                            moderator == null ? null : UUID.fromString(moderator),
                            result.getString("moderator_name"), result.getString("reason"),
                            result.getLong("muted_at"), result.getLong("expires_at"));
                }
            }
        }
        return null;
    }

    @Override
    public void addMute(MuteRecord mute) throws SQLException {
        String sql = "INSERT INTO " + mutesTable
                + " (player_uuid, player_name, moderator_uuid, moderator_name, reason, muted_at, expires_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?)";
        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, mute.playerUuid().toString());
            statement.setString(2, mute.playerName());
            statement.setString(3, mute.moderatorUuid() == null ? null : mute.moderatorUuid().toString());
            statement.setString(4, mute.moderatorName());
            statement.setString(5, mute.reason());
            statement.setLong(6, mute.mutedAt());
            statement.setLong(7, mute.expiresAt());
            statement.executeUpdate();
        }
    }

    @Override
    public void clearMutes(UUID playerUuid, long now) throws SQLException {
        String sql = "UPDATE " + mutesTable
                + " SET expires_at = ? WHERE player_uuid = ? AND (expires_at = 0 OR expires_at > ?)";
        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, now);
            statement.setString(2, playerUuid.toString());
            statement.setLong(3, now);
            statement.executeUpdate();
        }
    }

    @Override
    public void addReport(ReportRecord report) throws SQLException {
        String sql = "INSERT INTO " + reportsTable
                + " (id, reporter_uuid, reporter_name, target_uuid, target_name, reason, created_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?)";
        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, report.id().toString());
            statement.setString(2, report.reporterUuid().toString());
            statement.setString(3, report.reporterName());
            statement.setString(4, report.targetUuid().toString());
            statement.setString(5, report.targetName());
            statement.setString(6, report.reason());
            statement.setLong(7, report.createdAt());
            statement.executeUpdate();
        }
    }

    @Override
    public void recordEvents(Map<String, Long> events, long timestamp) throws SQLException {
        String sql = "INSERT INTO " + analyticsTable
                + " (event_type, event_date, event_count) VALUES (?, ?, ?) "
                + "ON DUPLICATE KEY UPDATE event_count = event_count + VALUES(event_count)";
        LocalDate date = Instant.ofEpochMilli(timestamp).atZone(ZoneOffset.UTC).toLocalDate();
        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            for (Map.Entry<String, Long> event : events.entrySet()) {
                statement.setString(1, event.getKey());
                statement.setDate(2, java.sql.Date.valueOf(date));
                statement.setLong(3, event.getValue());
                statement.addBatch();
            }
            statement.executeBatch();
        }
    }

    @Override
    public Map<String, Long> getAnalytics(long since) throws SQLException {
        LocalDate date = Instant.ofEpochMilli(since).atZone(ZoneOffset.UTC).toLocalDate();
        String sql = "SELECT event_type, SUM(event_count) AS total FROM " + analyticsTable
                + " WHERE event_date >= ? GROUP BY event_type";
        Map<String, Long> result = new HashMap<>();
        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setDate(1, java.sql.Date.valueOf(date));
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    result.put(rows.getString("event_type"), rows.getLong("total"));
                }
            }
        }
        return Map.copyOf(result);
    }

    @Override
    public void close() {
    }

    private Connection connect() throws SQLException {
        return DriverManager.getConnection(url, username, password);
    }

    private static long readUpdatedAt(ResultSet result, int columnIndex, boolean timestamp) throws SQLException {
        if (!timestamp) {
            return result.getLong(columnIndex);
        }
        Timestamp value = result.getTimestamp(columnIndex);
        return value == null ? 0 : value.getTime();
    }

    private static void bindUpdatedAt(
            PreparedStatement statement, int parameterIndex, long value, boolean timestamp) throws SQLException {
        if (timestamp) {
            statement.setTimestamp(parameterIndex, new Timestamp(value));
        } else {
            statement.setLong(parameterIndex, value);
        }
    }

    private static String identifier(String value) {
        if (value == null || !IDENTIFIER.matcher(value).matches()) {
            throw new IllegalArgumentException("Invalid MariaDB identifier: " + value);
        }
        return "`" + value + "`";
    }

    private static void requireDistinct(String type, String... identifiers) {
        Set<String> normalized = new java.util.HashSet<>();
        for (String identifier : identifiers) {
            if (!normalized.add(identifier.toLowerCase(Locale.ROOT))) {
                throw new IllegalArgumentException("MariaDB " + type + " names must be distinct.");
            }
        }
    }
}
