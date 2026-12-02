package com.example.c2monitor.backup;

/** 备份格式 v1：固定四个 ZIP 条目，拒绝额外内容与超限解压。 */
public final class BackupConstants {
    public static final int FORMAT_VERSION = 1;
    public static final String MIME = "application/zip";
    public static final String METADATA = "metadata.json";
    public static final String DATABASE = "rides.db";
    public static final String SETTINGS = "settings.json";
    public static final String MANIFEST = "manifest.json";
    public static final String[] CONTENT_FILES = {METADATA, DATABASE, SETTINGS};
    public static final String[] ALL_FILES = {METADATA, DATABASE, SETTINGS, MANIFEST};
    public static final long MAX_ENTRY_BYTES = 512L * 1024 * 1024;
    public static final long MAX_TOTAL_BYTES = 768L * 1024 * 1024;

    private BackupConstants() {}
}
