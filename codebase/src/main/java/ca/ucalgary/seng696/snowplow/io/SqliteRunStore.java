package ca.ucalgary.seng696.snowplow.io;

import ca.ucalgary.seng696.snowplow.monitoring.ActivityEvent;
import ca.ucalgary.seng696.snowplow.monitoring.ActivitySink;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.Map;

/**
 * SQLite index of runs and their event logs.
 *
 * <p>The design keeps runtime state in memory (A1 scope, A2 &sect;10.1); this store is an
 * output channel only, alongside the CSV log, so runs can be queried and compared later.
 * Tables follow the SimulationRun and LogRecord entries of the data dictionary
 * (A2 &sect;10.4); see src/main/resources/db/schema.sql.</p>
 */
public final class SqliteRunStore implements ActivitySink {

    private final Connection conn;
    private final PreparedStatement insertLog;
    private int pending;

    public SqliteRunStore(Path dbFile) throws IOException, SQLException {
        Files.createDirectories(dbFile.toAbsolutePath().getParent());
        conn = DriverManager.getConnection("jdbc:sqlite:" + dbFile);
        try (Statement st = conn.createStatement()) {
            for (String sql : loadSchema().split(";")) {
                if (!sql.isBlank()) {
                    st.execute(sql);
                }
            }
        }
        conn.setAutoCommit(false);
        insertLog = conn.prepareStatement("""
                INSERT INTO log_record (run_id, log_sequence, tick, wall_time, record_type, agent, counterpart,
                                        performative, protocol, conversation_id, platform, summary, detail)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)""");
    }

    private static String loadSchema() throws IOException {
        try (InputStream in = SqliteRunStore.class.getResourceAsStream("/db/schema.sql")) {
            if (in == null) {
                throw new IOException("schema.sql not found on classpath");
            }
            // Drop "--" comment lines so the ';' split below only sees SQL.
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).lines()
                    .filter(l -> !l.stripLeading().startsWith("--"))
                    .collect(java.util.stream.Collectors.joining("\n"));
        }
    }

    public synchronized void startRun(String runId, long seed, int tickSeconds, int horizonTicks, InputBundle in,
                                      Map<String, String> config) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO simulation_run (run_id, seed, tick_seconds, horizon_ticks, network_hash, fleet_hash,
                                            scenario_hash, fleet_size, config, started_at)
                VALUES (?,?,?,?,?,?,?,?,?,?)""")) {
            ps.setString(1, runId);
            ps.setLong(2, seed);
            ps.setInt(3, tickSeconds);
            ps.setInt(4, horizonTicks);
            ps.setString(5, in.networkHash());
            ps.setString(6, in.fleetHash());
            ps.setString(7, in.scenarioHash());
            ps.setInt(8, in.fleet().size());
            ps.setString(9, config.toString());
            ps.setString(10, Instant.now().toString());
            ps.executeUpdate();
        }
        conn.commit();
    }

    public synchronized void finishRun(String runId, String outcome, int lastTick) throws SQLException {
        flush();
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE simulation_run SET ended_at = ?, outcome = ?, last_tick = ? WHERE run_id = ?")) {
            ps.setString(1, Instant.now().toString());
            ps.setString(2, outcome);
            ps.setInt(3, lastTick);
            ps.setString(4, runId);
            ps.executeUpdate();
        }
        conn.commit();
    }

    @Override
    public synchronized void accept(ActivityEvent e) {
        try {
            insertLog.setString(1, e.runId());
            insertLog.setLong(2, e.logSequence());
            insertLog.setInt(3, e.tick());
            insertLog.setString(4, e.wallTime().toString());
            insertLog.setString(5, e.type().name());
            insertLog.setString(6, e.agent());
            insertLog.setString(7, e.counterpart());
            insertLog.setString(8, e.performative());
            insertLog.setString(9, e.protocol());
            insertLog.setString(10, e.conversationId());
            insertLog.setInt(11, e.platform() ? 1 : 0);
            insertLog.setString(12, e.summary());
            insertLog.setString(13, e.detail());
            insertLog.addBatch();
            if (++pending >= 200) {
                flush();
            }
        } catch (SQLException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private void flush() throws SQLException {
        if (pending > 0) {
            insertLog.executeBatch();
            conn.commit();
            pending = 0;
        }
    }

    @Override
    public synchronized void close() {
        try {
            flush();
            insertLog.close();
            conn.close();
        } catch (SQLException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
