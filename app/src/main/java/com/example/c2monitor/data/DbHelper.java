package com.example.c2monitor.data;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

/** SQLite v1 建库与迁移桩。 */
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
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE rides ADD COLUMN origin TEXT NOT NULL DEFAULT 'MANUAL'");
            db.execSQL("ALTER TABLE rides ADD COLUMN pause_reason TEXT NOT NULL DEFAULT 'NONE'");
        }
    }
}
