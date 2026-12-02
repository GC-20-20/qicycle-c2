package com.example.c2monitor.data;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

/** SQLite 建库与迁移桩（当前 v4）。 */
public class DbHelper extends SQLiteOpenHelper {
    public DbHelper(Context context) {
        super(context, DbContract.DB_NAME, null, DbContract.DB_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL(DbContract.CREATE_RIDES);
        db.execSQL(DbContract.CREATE_SAMPLES);
        db.execSQL(DbContract.CREATE_STATE);
        db.execSQL(DbContract.CREATE_INDEX_SAMPLES);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        db.beginTransaction();
        try {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE rides ADD COLUMN origin TEXT NOT NULL DEFAULT 'MANUAL'");
            db.execSQL("ALTER TABLE rides ADD COLUMN pause_reason TEXT NOT NULL DEFAULT 'NONE'");
        }
        if (oldVersion < 3) {
            // v3 初版曾把旧记录默认成 MANUAL，那是猜测；无法从采样反推，见 v4 修正。
            db.execSQL("ALTER TABLE rides ADD COLUMN end_reason TEXT NOT NULL DEFAULT 'UNKNOWN'");
        }
        if (oldVersion < 4) {
            // 一次性修正：v3 初版误写的历史 MANUAL 全部重置为 UNKNOWN。
            // 只影响升级前已落库的旧记录；之后新写入的 MANUAL 是真实手动结束，不会被重置。
            db.execSQL("UPDATE rides SET end_reason = 'UNKNOWN' WHERE end_reason = 'MANUAL'");
        }
        if (oldVersion < 5) {
            db.execSQL("ALTER TABLE rides ADD COLUMN uuid TEXT");
            db.execSQL("ALTER TABLE rides ADD COLUMN content_hash TEXT");
            db.execSQL("CREATE UNIQUE INDEX idx_rides_uuid ON rides(uuid) "
                    + "WHERE uuid IS NOT NULL AND uuid <> ''");
            // 永久 UUID 与内容哈希由 Repository 在升级后的首个事务内逐条补齐。
        }
        db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }
}
