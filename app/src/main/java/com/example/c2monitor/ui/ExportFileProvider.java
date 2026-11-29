package com.example.c2monitor.ui;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.UriMatcher;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;

/** 极简 FileProvider：仅用于把 App 私有 exports/ 目录下的文件安全分享给系统。 */
public class ExportFileProvider extends ContentProvider {
    private static final String AUTHORITY = "com.example.c2monitor.exportfiles";
    private static final UriMatcher MATCHER = new UriMatcher(UriMatcher.NO_MATCH);
    static { MATCHER.addURI(AUTHORITY, "exports/*", 1); }

    public static Uri uriFor(File file) {
        return Uri.parse("content://" + AUTHORITY + "/exports/" + file.getName());
    }

    @Override public boolean onCreate() { return true; }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (MATCHER.match(uri) != 1) throw new FileNotFoundException("Bad uri: " + uri);
        String name = uri.getLastPathSegment();
        if (name == null || name.isEmpty() || name.contains("/") || name.contains("\\")
                || name.indexOf(File.separatorChar) >= 0 || ".".equals(name) || "..".equals(name)) {
            throw new FileNotFoundException("Bad file name: " + name);
        }
        File dir = new File(getContext().getExternalFilesDir(null), "exports");
        File file = new File(dir, name);
        if (!file.exists()) throw new FileNotFoundException(file.getPath());
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Cursor query(Uri uri, String[] p, String s, String[] a, String o) { return null; }
    @Override public String getType(Uri uri) {
        String n = uri.getLastPathSegment();
        if (n != null && n.endsWith(".csv")) return "text/csv";
        if (n != null && n.endsWith(".gpx")) return "application/gpx+xml";
        return "application/octet-stream";
    }
    @Override public Uri insert(Uri uri, ContentValues v) { return null; }
    @Override public int delete(Uri uri, String s, String[] a) { return 0; }
    @Override public int update(Uri uri, ContentValues v, String s, String[] a) { return 0; }
}
