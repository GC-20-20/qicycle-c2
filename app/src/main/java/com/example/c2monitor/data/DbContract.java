package com.example.c2monitor.data;

/** SQLite v5 契约：骑行永久 UUID/内容哈希；按用户决定裁剪，无体重/卡路里/负荷字段。 */
public final class DbContract {
    public static final String DB_NAME = "c2monitor.db";
    public static final int DB_VERSION = 5;

    public static final String CREATE_RIDES =
        "CREATE TABLE rides (" +
        "id INTEGER PRIMARY KEY AUTOINCREMENT," +
        "uuid TEXT NOT NULL UNIQUE," +
        "start_ms INTEGER NOT NULL, end_ms INTEGER NOT NULL," +
        "elapsed_ms INTEGER NOT NULL, moving_ms INTEGER NOT NULL," +
        "distance_m REAL NOT NULL, distance_source TEXT NOT NULL," +
        "avg_speed_kmh REAL NOT NULL, avg_moving_kmh REAL NOT NULL, max_speed_kmh REAL NOT NULL," +
        "origin TEXT NOT NULL DEFAULT 'UNKNOWN', end_reason TEXT NOT NULL DEFAULT 'UNKNOWN'," +
        "pause_reason TEXT NOT NULL DEFAULT 'NONE'," +
        "content_hash TEXT," +
        "notes TEXT)";

    public static final String CREATE_SAMPLES =
        "CREATE TABLE ride_samples (" +
        "id INTEGER PRIMARY KEY AUTOINCREMENT, ride_id INTEGER NOT NULL," +
        "t_ms INTEGER NOT NULL, speed_kmh REAL NOT NULL, speed_source TEXT NOT NULL," +
        "lat REAL, lng REAL, gps_accuracy_m REAL, gps_speed_mps REAL," +
        "battery_pct INTEGER, pulse_raw INTEGER, is_moving INTEGER NOT NULL)";

    public static final String CREATE_STATE =
        "CREATE TABLE app_state (key TEXT PRIMARY KEY, value TEXT)";

    public static final String CREATE_INDEX_SAMPLES =
        "CREATE INDEX idx_samples_ride_t ON ride_samples(ride_id, t_ms)";

    private DbContract() {}
}
