-- SQLite store for run records and event logs.
-- Runtime state stays in memory (A2 §10.1); this database is an output index only.
-- Tables follow SimulationRun and LogRecord in the data dictionary (A2 §10.4).

CREATE TABLE IF NOT EXISTS simulation_run (
    run_id         TEXT PRIMARY KEY,
    seed           INTEGER NOT NULL,
    tick_seconds   INTEGER NOT NULL CHECK (tick_seconds > 0),
    horizon_ticks  INTEGER NOT NULL CHECK (horizon_ticks > 0),
    network_hash   TEXT NOT NULL,
    fleet_hash     TEXT NOT NULL,
    scenario_hash  TEXT NOT NULL,
    fleet_size     INTEGER NOT NULL,
    config         TEXT NOT NULL,
    started_at     TEXT NOT NULL,
    ended_at       TEXT,
    outcome        TEXT,
    last_tick      INTEGER
);

CREATE TABLE IF NOT EXISTS log_record (
    run_id          TEXT NOT NULL REFERENCES simulation_run(run_id),
    log_sequence    INTEGER NOT NULL,
    tick            INTEGER NOT NULL,
    wall_time       TEXT NOT NULL,
    record_type     TEXT NOT NULL,
    agent           TEXT,
    counterpart     TEXT,
    performative    TEXT,
    protocol        TEXT,
    conversation_id TEXT,
    platform        INTEGER NOT NULL DEFAULT 0,
    summary         TEXT,
    detail          TEXT,
    PRIMARY KEY (run_id, log_sequence)
);

CREATE INDEX IF NOT EXISTS idx_log_type ON log_record (run_id, record_type);
CREATE INDEX IF NOT EXISTS idx_log_agent ON log_record (run_id, agent)
