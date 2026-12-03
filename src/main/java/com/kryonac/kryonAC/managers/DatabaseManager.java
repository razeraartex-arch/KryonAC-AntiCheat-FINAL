package com.kryonac.kryonAC.managers;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.prediction.MovementTraceRow;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.bukkit.Bukkit;

import java.io.File;
import java.sql.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Set;

public class DatabaseManager {

    private final KryonAC plugin;
    private HikariDataSource dataSource;
    private String dbType; // "file" or "mysql"
    private boolean enabled;

    // Store config from database.yml
    private boolean storePlayerData = true;
    private boolean logViolations = true;
    private boolean logKicks = true;
    private boolean logBans = true;
    private boolean logStaffActions = true;

    // Cleanup config from database.yml
    private boolean cleanupEnabled = true;
    private int cleanupDays = 30;

    public DatabaseManager(KryonAC plugin) {
        this.plugin = plugin;
    }

    public boolean initialize() {
        File dbFile = new File(plugin.getDataFolder(), "database.yml");
        if (!dbFile.exists()) {
            plugin.saveResource("database.yml", false);
        }
        org.bukkit.configuration.file.YamlConfiguration config =
                org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(dbFile);

        this.dbType = config.getString("database.database-type", "SQLite");
        this.enabled = true;

        // Load store config
        this.storePlayerData = config.getBoolean("store.player-data", true);
        this.logViolations = config.getBoolean("store.alerts", true);
        this.logKicks = config.getBoolean("store.kicks", true);
        this.logBans = config.getBoolean("store.bans", true);
        this.logStaffActions = config.getBoolean("store.staff-actions", true);

        // Load cleanup config and schedule
        this.cleanupEnabled = config.getBoolean("cleanup.enabled", true);
        this.cleanupDays = config.getInt("cleanup.days", 30);
        if (cleanupEnabled) scheduleCleanup();

        try {
            HikariConfig hikari = new HikariConfig();
            hikari.setMaximumPoolSize(10);
            hikari.setMinimumIdle(2);
            hikari.setConnectionTimeout(5000);
            hikari.setIdleTimeout(30000);
            hikari.setMaxLifetime(600000);

            if ("mysql".equalsIgnoreCase(dbType)) {
                String host = config.getString("database.database-address", "127.0.0.1");
                int port = config.getInt("database.port", 3306);
                String database = config.getString("database.database-name", "kryonac");
                String user = config.getString("database.username", "root");
                String password = config.getString("database.password", "");

                hikari.setDriverClassName("com.mysql.cj.jdbc.Driver");
                hikari.setJdbcUrl("jdbc:mysql://" + host + ":" + port + "/" + database
                        + "?useSSL=false&connectTimeout=3000");
                hikari.setUsername(user);
                hikari.setPassword(password);
            } else {
                String dbName = config.getString("database.database-name", "kryonac");
                File sqliteFile = new File(plugin.getDataFolder(), dbName + ".db");
                hikari.setDriverClassName("org.sqlite.JDBC");
                hikari.setJdbcUrl("jdbc:sqlite:" + sqliteFile.getAbsolutePath());
                hikari.setConnectionTestQuery("SELECT 1");
                hikari.setMaximumPoolSize(1);
            }

            this.dataSource = new HikariDataSource(hikari);
            createTables();
            plugin.getLogger().info("[KryonAC-DB] Connected (" + dbType + ")");
            return true;
        } catch (Exception e) {
            plugin.getLogger().severe("[KryonAC-DB] Failed to initialize: " + e.getMessage());
            this.enabled = false;
            return false;
        }
    }

    public void shutdown() {
        if (dataSource != null && !dataSource.isClosed()) {
            dataSource.close();
        }
    }

    public boolean isEnabled() {
        return enabled && dataSource != null && !dataSource.isClosed();
    }

    public boolean isStorePlayerData() { return storePlayerData; }
    public boolean isLogViolations() { return logViolations; }
    public boolean isLogKicks() { return logKicks; }
    public boolean isLogBans() { return logBans; }
    public boolean isLogStaffActions() { return logStaffActions; }
    public int getCleanupDays() { return cleanupDays; }

    private void scheduleCleanup() {
        Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, () -> {
            if (!isEnabled()) return;
            long cutoff = System.currentTimeMillis() - (cleanupDays * 86400000L);
            deleteOldAlerts(cutoff);
            deleteOldAiReviews(cutoff);
            deleteOldMovementTraces(cutoff);
        }, cleanupDays * 86400L * 20L / 2, cleanupDays * 86400L * 20L / 2);
    }

    private Connection getConnection() throws SQLException {
        return dataSource.getConnection();
    }

    public void insertAiReview(UUID uuid, String conclusion, String thinking, String reasoning, int flagsCount, String flagsSummary, String model) {
        if (!isEnabled()) return;
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "INSERT INTO kryonac_ai_reviews (uuid,conclusion,thinking,reasoning,flags_count,flags_summary,timestamp,model) VALUES(?,?,?,?,?,?,?,?)")) {
            ps.setString(1, uuid.toString());
            ps.setString(2, conclusion);
            ps.setString(3, thinking);
            ps.setString(4, reasoning);
            ps.setInt(5, flagsCount);
            ps.setString(6, flagsSummary);
            ps.setLong(7, System.currentTimeMillis());
            ps.setString(8, model);
            ps.executeUpdate();
        } catch (SQLException e) {
            plugin.getLogger().warning("[KryonAC-DB] insertAiReview error: " + e.getMessage());
        }
    }

    static final String TRACE_INSERT_SQL = buildTraceInsert();

    static String buildTraceInsert() {
        StringBuilder columns = new StringBuilder();
        StringBuilder marks = new StringBuilder();
        for (String[] column : MovementTraceRow.COLUMNS) {
            if (columns.length() > 0) {
                columns.append(',');
                marks.append(',');
            }
            columns.append(column[0]);
            marks.append('?');
        }
        return "INSERT INTO kryonac_movement_trace (" + columns + ") VALUES(" + marks + ")";
    }

    public void insertMovementTraces(List<MovementTraceRow> rows) {
        if (!isEnabled() || rows.isEmpty()) return;
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(TRACE_INSERT_SQL)) {
            conn.setAutoCommit(false);
            for (MovementTraceRow r : rows) {
                Object[] values = r.values();
                for (int i = 0; i < values.length; i++) {
                    ps.setObject(i + 1, values[i]);
                }
                ps.addBatch();
            }
            ps.executeBatch();
            conn.commit();
        } catch (SQLException e) {
            plugin.getLogger().warning("[KryonAC-DB] insertMovementTraces error: " + e.getMessage());
        }
    }

    public void insertTraceSession(long sessionId, String uuid, String name, String brand, String clientVersion,
                                   String pluginVersion, String settings) {
        if (!isEnabled()) return;
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "INSERT INTO kryonac_trace_sessions (session_id,uuid,name,brand,client_version,plugin_version,settings,started) VALUES(?,?,?,?,?,?,?,?)")) {
            ps.setLong(1, sessionId);
            ps.setString(2, uuid);
            ps.setString(3, name);
            ps.setString(4, brand);
            ps.setString(5, clientVersion);
            ps.setString(6, pluginVersion);
            ps.setString(7, settings);
            ps.setLong(8, System.currentTimeMillis());
            ps.executeUpdate();
        } catch (SQLException e) {
            plugin.getLogger().warning("[KryonAC-DB] insertTraceSession error: " + e.getMessage());
        }
    }

    /**
     * Writes one player's trace since {@code since} as CSV in the format TraceReplayTest reads:
     * name,timestamp,x,y,z,on_ground,w,a,s,d,jump,sneak,sprint,friction.
     *
     * @return the number of rows written, or -1 on error
     */
    public int exportTraceCsv(String player, long since, File out) {
        if (!isEnabled()) return -1;
        int count = 0;
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT name,timestamp,x,y,z,on_ground,w,a,s,d,jump,sneak,sprint,friction FROM kryonac_movement_trace WHERE name=? AND timestamp>=? ORDER BY timestamp,id");
             java.io.BufferedWriter writer = java.nio.file.Files.newBufferedWriter(out.toPath())) {
            ps.setString(1, player);
            ps.setLong(2, since);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    StringBuilder line = new StringBuilder();
                    for (int i = 1; i <= 14; i++) {
                        if (i > 1) line.append(',');
                        line.append(rs.getString(i));
                    }
                    writer.write(line.toString());
                    writer.newLine();
                    count++;
                }
            }
        } catch (SQLException | java.io.IOException e) {
            plugin.getLogger().warning("[KryonAC-DB] exportTraceCsv error: " + e.getMessage());
            return -1;
        }
        return count;
    }

    private void createMovementTraceTables(Statement st) throws SQLException {
        StringBuilder ddl = new StringBuilder("CREATE TABLE IF NOT EXISTS kryonac_movement_trace (id INTEGER PRIMARY KEY ")
                .append(isMySQL() ? "AUTO_INCREMENT" : "AUTOINCREMENT");
        for (String[] column : MovementTraceRow.COLUMNS) {
            ddl.append(", ").append(column[0]).append(' ').append(column[1]);
        }
        ddl.append(')');
        st.executeUpdate(ddl.toString());

        // Databases made by an older build lack the newer columns: add whatever is missing.
        Set<String> existing = new HashSet<>();
        try (ResultSet rs = st.getConnection().getMetaData().getColumns(null, null, "kryonac_movement_trace", null)) {
            while (rs.next()) {
                existing.add(rs.getString("COLUMN_NAME").toLowerCase());
            }
        }
        for (String[] column : MovementTraceRow.COLUMNS) {
            if (existing.contains(column[0])) continue;
            try {
                st.executeUpdate("ALTER TABLE kryonac_movement_trace ADD COLUMN " + column[0] + " "
                        + column[1].replace(" NOT NULL", ""));
            } catch (SQLException e) {
                plugin.getLogger().warning("[KryonAC-DB] Could not add trace column " + column[0] + ": " + e.getMessage());
            }
        }
        try {
            st.executeUpdate("CREATE INDEX IF NOT EXISTS idx_trace_uuid_ts ON kryonac_movement_trace(uuid, timestamp)");
        } catch (SQLException ignored) {
            // MySQL without IF NOT EXISTS support: the index is already there
        }

        st.executeUpdate(
                "CREATE TABLE IF NOT EXISTS kryonac_trace_sessions (" +
                "  id INTEGER PRIMARY KEY " + (isMySQL() ? "AUTO_INCREMENT" : "AUTOINCREMENT") + "," +
                "  session_id BIGINT, uuid VARCHAR(36), name VARCHAR(16)," +
                "  brand VARCHAR(128), client_version VARCHAR(48), plugin_version VARCHAR(32)," +
                "  settings TEXT, started BIGINT" +
                ")"
        );

        // Every alert with the trace rows from the two seconds before it: start from an alert, see the moves.
        String contextView = "SELECT a.id AS alert_id, a.check_name AS alert_check, a.vl AS alert_vl, "
                + "a.info AS alert_info, a.timestamp AS alert_ts, t.* "
                + "FROM kryonac_alerts a JOIN kryonac_movement_trace t ON t.uuid = a.uuid "
                + "AND t.timestamp BETWEEN a.timestamp - 2000 AND a.timestamp + 150";
        try {
            if (isMySQL()) {
                st.executeUpdate("CREATE OR REPLACE VIEW kryonac_alert_context AS " + contextView);
            } else {
                st.executeUpdate("DROP VIEW IF EXISTS kryonac_alert_context");
                st.executeUpdate("CREATE VIEW kryonac_alert_context AS " + contextView);
            }
        } catch (SQLException e) {
            plugin.getLogger().warning("[KryonAC-DB] Could not create kryonac_alert_context: " + e.getMessage());
        }
    }

    private static int bit(boolean value) {
        return value ? 1 : 0;
    }

    public void deleteOldMovementTraces(long cutoff) {
        if (!isEnabled()) return;
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement("DELETE FROM kryonac_movement_trace WHERE timestamp<?")) {
            ps.setLong(1, cutoff);
            ps.executeUpdate();
        } catch (SQLException e) {
            plugin.getLogger().warning("[KryonAC-DB] deleteOldMovementTraces error: " + e.getMessage());
        }
    }

    public void deleteOldAiReviews(long cutoff) {
        if (!isEnabled()) return;
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement("DELETE FROM kryonac_ai_reviews WHERE timestamp<?")) {
            ps.setLong(1, cutoff);
            int deleted = ps.executeUpdate();
            if (deleted > 0) {
                plugin.getLogger().info("[KryonAC-DB] Cleaned " + deleted + " old AI review records");
            }
        } catch (SQLException e) {
            plugin.getLogger().warning("[KryonAC-DB] deleteOldAiReviews error: " + e.getMessage());
        }
    }

    private void createTables() {
        try (Connection conn = getConnection(); Statement st = conn.createStatement()) {
            st.executeUpdate(
                    "CREATE TABLE IF NOT EXISTS kryonac_players (" +
                    "  uuid VARCHAR(36) PRIMARY KEY," +
                    "  name VARCHAR(16) NOT NULL," +
                    "  ip VARCHAR(45) DEFAULT ''," +
                    "  brand VARCHAR(64) DEFAULT ''," +
                    "  version VARCHAR(16) DEFAULT ''," +
                    "  staffmode INT DEFAULT 0," +
                    "  muted INT DEFAULT 0," +
                    "  device_banned INT DEFAULT 0," +
                    "  locale VARCHAR(10) DEFAULT ''" +
                    ")"
            );
            st.executeUpdate(
                    "CREATE TABLE IF NOT EXISTS kryonac_alerts (" +
                    "  id INTEGER PRIMARY KEY " + (isMySQL() ? "AUTO_INCREMENT" : "AUTOINCREMENT") + "," +
                    "  uuid VARCHAR(36) NOT NULL," +
                    "  check_name VARCHAR(32) NOT NULL," +
                    "  info TEXT DEFAULT ''," +
                    "  vl REAL DEFAULT 0," +
                    "  world VARCHAR(64) DEFAULT ''," +
                    "  timestamp BIGINT NOT NULL" +
                    ")"
            );
            st.executeUpdate(
                    "CREATE TABLE IF NOT EXISTS kryonac_device_bans (" +
                    "  uuid VARCHAR(36) PRIMARY KEY," +
                    "  name VARCHAR(16) NOT NULL," +
                    "  ip VARCHAR(45) DEFAULT ''," +
                    "  reason TEXT DEFAULT ''," +
                    "  client VARCHAR(64) DEFAULT ''," +
                    "  locale VARCHAR(10) DEFAULT ''," +
                    "  banned_at BIGINT DEFAULT 0" +
                    ")"
            );
            // Migration for databases created before device bans had an expiry (0 = permanent).
            try {
                st.executeUpdate("ALTER TABLE kryonac_device_bans ADD COLUMN expires_at BIGINT DEFAULT 0");
            } catch (SQLException ignored) {
                // Column already exists
            }
            st.executeUpdate(
                    "CREATE TABLE IF NOT EXISTS kryonac_ai_reviews (" +
                    "  id INTEGER PRIMARY KEY " + (isMySQL() ? "AUTO_INCREMENT" : "AUTOINCREMENT") + "," +
                    "  uuid VARCHAR(36) NOT NULL," +
                    "  conclusion VARCHAR(16) DEFAULT ''," +
                    "  thinking TEXT DEFAULT ''," +
                    "  reasoning TEXT DEFAULT ''," +
                    "  flags_count INT DEFAULT 0," +
                    "  flags_summary TEXT DEFAULT ''," +
                    "  timestamp BIGINT NOT NULL," +
                    "  model VARCHAR(32) DEFAULT ''" +
                    ")"
            );
            st.executeUpdate("CREATE INDEX IF NOT EXISTS idx_players_name ON kryonac_players(name)");
            st.executeUpdate("CREATE INDEX IF NOT EXISTS idx_alerts_uuid ON kryonac_alerts(uuid)");
            st.executeUpdate("CREATE INDEX IF NOT EXISTS idx_alerts_ts ON kryonac_alerts(timestamp)");
            createMovementTraceTables(st);
        } catch (SQLException e) {
            plugin.getLogger().severe("[KryonAC-DB] Failed to create tables: " + e.getMessage());
        }
    }

    private boolean isMySQL() {
        return "mysql".equalsIgnoreCase(dbType);
    }

    public boolean hasPlayer(UUID uuid) {
        if (!isEnabled()) return false;
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT 1 FROM kryonac_players WHERE uuid=?")) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            plugin.getLogger().warning("[KryonAC-DB] hasPlayer error: " + e.getMessage());
            return false;
        }
    }

    public void savePlayer(UUID uuid, String name, String ip, String brand, String version,
                           boolean staffMode, boolean muted,
                           boolean deviceBanned, String locale) {
        if (!isEnabled() || !storePlayerData) return;
        try (Connection conn = getConnection()) {
            // Step 1: INSERT OR IGNORE — creates the row if the player is new
            String insertSql = isMySQL()
                    ? "INSERT IGNORE INTO kryonac_players "
                    : "INSERT OR IGNORE INTO kryonac_players ";
            try (PreparedStatement ps = conn.prepareStatement(
                    insertSql +
                    "(uuid,name,ip,brand,version,staffmode,muted,device_banned,locale) " +
                    "VALUES(?,?,?,?,?,?,?,?,?)")) {
                ps.setString(1, uuid.toString());
                ps.setString(2, name);
                ps.setString(3, ip);
                ps.setString(4, brand);
                ps.setString(5, version);
                ps.setInt(6, staffMode ? 1 : 0);
                ps.setInt(7, muted ? 1 : 0);
                ps.setInt(8, deviceBanned ? 1 : 0);
                ps.setString(9, locale);
                ps.executeUpdate();
            }
            // Step 2: UPDATE the mutable fields for existing players
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE kryonac_players SET name=?,ip=?,brand=?,version=?,staffmode=?,muted=?,device_banned=?,locale=? " +
                    "WHERE uuid=?")) {
                ps.setString(1, name);
                ps.setString(2, ip);
                ps.setString(3, brand);
                ps.setString(4, version);
                ps.setInt(5, staffMode ? 1 : 0);
                ps.setInt(6, muted ? 1 : 0);
                ps.setInt(7, deviceBanned ? 1 : 0);
                ps.setString(8, locale);
                ps.setString(9, uuid.toString());
                ps.executeUpdate();
            }
        } catch (SQLException e) {
            plugin.getLogger().warning("[KryonAC-DB] savePlayer error: " + e.getMessage());
        }
    }

    private static final Set<String> SAFE_FIELDS = Set.of(
            "staffmode", "muted", "banned", "warns", "kicks", "bans", "ips",
            "lastlogin", "lastip", "firstseen", "brand", "version",
            "lastbrand", "lastversion"
    );

    public void updatePlayerField(UUID uuid, String field, Object value) {
        if (!isEnabled()) return;
        if (!SAFE_FIELDS.contains(field)) {
            plugin.getLogger().warning("[KryonAC-DB] updatePlayerField blocked unsafe field: " + field);
            return;
        }
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "UPDATE kryonac_players SET " + field + "=? WHERE uuid=?")) {
            ps.setObject(1, value);
            ps.setString(2, uuid.toString());
            ps.executeUpdate();
        } catch (SQLException e) {
            plugin.getLogger().warning("[KryonAC-DB] updatePlayerField error: " + e.getMessage());
        }
    }

    public Map<String, Object> getPlayer(UUID uuid) {
        if (!isEnabled()) return null;
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT * FROM kryonac_players WHERE uuid=?")) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rowToMap(rs);
            }
        } catch (SQLException e) {
            plugin.getLogger().warning("[KryonAC-DB] getPlayer error: " + e.getMessage());
        }
        return null;
    }

    public UUID resolveUUIDByName(String name) {
        if (!isEnabled()) return null;
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT uuid FROM kryonac_players WHERE name=?")) {
            ps.setString(1, name);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return UUID.fromString(rs.getString("uuid"));
            }
        } catch (SQLException e) {
            plugin.getLogger().warning("[KryonAC-DB] resolveUUIDByName error: " + e.getMessage());
        }
        return null;
    }

    public List<Map<String, Object>> getPlayersByIP(String ip) {
        List<Map<String, Object>> results = new ArrayList<>();
        if (!isEnabled()) return results;
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT * FROM kryonac_players WHERE ip=?")) {
            ps.setString(1, ip);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) results.add(rowToMap(rs));
            }
        } catch (SQLException e) {
            plugin.getLogger().warning("[KryonAC-DB] getPlayersByIP error: " + e.getMessage());
        }
        return results;
    }

    public List<Map<String, Object>> getAllPlayers() {
        List<Map<String, Object>> results = new ArrayList<>();
        if (!isEnabled()) return results;
        try (Connection conn = getConnection();
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT * FROM kryonac_players")) {
            while (rs.next()) results.add(rowToMap(rs));
        } catch (SQLException e) {
            plugin.getLogger().warning("[KryonAC-DB] getAllPlayers error: " + e.getMessage());
        }
        return results;
    }

    public void insertAlert(UUID uuid, String checkName, String info, double vl, String world, long timestamp) {
        if (!isEnabled()) return;
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "INSERT INTO kryonac_alerts (uuid,check_name,info,vl,world,timestamp) VALUES(?,?,?,?,?,?)")) {
            ps.setString(1, uuid.toString());
            ps.setString(2, checkName);
            ps.setString(3, info);
            ps.setDouble(4, vl);
            ps.setString(5, world);
            ps.setLong(6, timestamp);
            ps.executeUpdate();
        } catch (SQLException e) {
            plugin.getLogger().warning("[KryonAC-DB] insertAlert error: " + e.getMessage());
        }
    }

    public List<Map<String, Object>> getAlerts(UUID uuid, long since) {
        List<Map<String, Object>> results = new ArrayList<>();
        if (!isEnabled()) return results;
        String sql = uuid != null
                ? "SELECT * FROM kryonac_alerts WHERE uuid=? AND timestamp>=? ORDER BY timestamp DESC LIMIT 200"
                : "SELECT * FROM kryonac_alerts WHERE timestamp>=? ORDER BY timestamp DESC LIMIT 2000";
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            if (uuid != null) ps.setString(1, uuid.toString());
            ps.setLong(uuid != null ? 2 : 1, since);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) results.add(rowToMap(rs));
            }
        } catch (SQLException e) {
            plugin.getLogger().warning("[KryonAC-DB] getAlerts error: " + e.getMessage());
        }
        return results;
    }

    public int getAlertCount(UUID uuid) {
        if (!isEnabled()) return 0;
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT COUNT(*) FROM kryonac_alerts WHERE uuid=?")) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getInt(1);
            }
        } catch (SQLException e) {
            plugin.getLogger().warning("[KryonAC-DB] getAlertCount error: " + e.getMessage());
        }
        return 0;
    }

    public void deleteOldAlerts(long cutoff) {
        if (!isEnabled()) return;
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement("DELETE FROM kryonac_alerts WHERE timestamp<?")) {
            ps.setLong(1, cutoff);
            int deleted = ps.executeUpdate();
            if (deleted > 0) {
                plugin.getLogger().info("[KryonAC-DB] Cleaned " + deleted + " old alert records");
            }
        } catch (SQLException e) {
            plugin.getLogger().warning("[KryonAC-DB] deleteOldAlerts error: " + e.getMessage());
        }
    }

    /**
     * @param expiresAt epoch millis when the ban ends, or 0 for a permanent ban
     */
    public void banDevice(UUID uuid, String name, String ip, String reason, String client, String locale, long expiresAt) {
        if (!isEnabled()) return;
        String banSql = isMySQL()
                ? "REPLACE INTO kryonac_device_bans (uuid,name,ip,reason,client,locale,banned_at,expires_at) VALUES(?,?,?,?,?,?,?,?)"
                : "INSERT OR REPLACE INTO kryonac_device_bans (uuid,name,ip,reason,client,locale,banned_at,expires_at) VALUES(?,?,?,?,?,?,?,?)";
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(banSql)) {
            ps.setString(1, uuid.toString());
            ps.setString(2, name);
            ps.setString(3, ip);
            ps.setString(4, reason);
            ps.setString(5, client);
            ps.setString(6, locale);
            ps.setLong(7, System.currentTimeMillis());
            ps.setLong(8, expiresAt);
            ps.executeUpdate();
        } catch (SQLException e) {
            plugin.getLogger().warning("[KryonAC-DB] banDevice error: " + e.getMessage());
        }
    }

    public void unbanDevice(UUID uuid) {
        if (!isEnabled()) return;
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement("DELETE FROM kryonac_device_bans WHERE uuid=?")) {
            ps.setString(1, uuid.toString());
            ps.executeUpdate();
        } catch (SQLException e) {
            plugin.getLogger().warning("[KryonAC-DB] unbanDevice error: " + e.getMessage());
        }
    }

    public boolean isDeviceBanned(UUID uuid) {
        return getActiveDeviceBanReason(uuid) != null;
    }

    /**
     * Returns the reason of an active device ban on this IP, or null. Used to block alts that
     * reconnect from an IP that was device-banned. Blank and local addresses never match.
     */
    public String getActiveDeviceBanReasonByIp(String ip) {
        if (!isEnabled() || ip == null || ip.isEmpty()
                || ip.equals("0.0.0.0") || ip.equals("127.0.0.1")) return null;
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT reason, expires_at FROM kryonac_device_bans WHERE ip=?")) {
            ps.setString(1, ip);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long expiresAt = rs.getLong("expires_at");
                    if (expiresAt == 0 || System.currentTimeMillis() < expiresAt) {
                        String reason = rs.getString("reason");
                        return reason != null ? reason : "";
                    }
                }
                return null;
            }
        } catch (SQLException e) {
            plugin.getLogger().warning("[KryonAC-DB] getActiveDeviceBanReasonByIp error: " + e.getMessage());
            return null;
        }
    }

    /**
     * Returns the reason of an active device ban, or null if the player is not banned.
     * Expired bans are removed and reported as not banned.
     */
    public String getActiveDeviceBanReason(UUID uuid) {
        if (!isEnabled()) return null;
        String reason;
        long expiresAt;
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT reason, expires_at FROM kryonac_device_bans WHERE uuid=?")) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                reason = rs.getString("reason");
                expiresAt = rs.getLong("expires_at");
            }
        } catch (SQLException e) {
            plugin.getLogger().warning("[KryonAC-DB] isDeviceBanned error: " + e.getMessage());
            return null;
        }
        if (expiresAt > 0 && System.currentTimeMillis() >= expiresAt) {
            unbanDevice(uuid);
            return null;
        }
        return reason != null ? reason : "";
    }

    private Map<String, Object> rowToMap(ResultSet rs) throws SQLException {
        Map<String, Object> row = new LinkedHashMap<>();
        for (int i = 1; i <= rs.getMetaData().getColumnCount(); i++) {
            row.put(rs.getMetaData().getColumnLabel(i), rs.getObject(i));
        }
        return row;
    }
}
