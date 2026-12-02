package com.example.c2monitor.backup;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** 固定条目与 manifest 校验；流式落临时文件，未全部通过不留下可导入内容。 */
public final class BackupZip {
    private BackupZip() {}

    public static Map<String, String> verifyAndExtract(InputStream input, File dir) throws IOException {
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("cannot create backup directory");
        Map<String, File> staged = new LinkedHashMap<>();
        Set<String> seen = new HashSet<>();
        long total = 0;
        try (ZipInputStream zip = new ZipInputStream(input)) {
            ZipEntry entry;
            byte[] buffer = new byte[8192];
            while ((entry = zip.getNextEntry()) != null) {
                String name = entry.getName();
                if (entry.isDirectory() || !seen.add(name) || !Arrays.asList(BackupConstants.ALL_FILES).contains(name))
                    throw new IOException("invalid or duplicate entry");
                long entrySize = 0;
                File target = new File(dir, name);
                File tmp = new File(dir, name + ".partial");
                staged.put(name, tmp);
                try (FileOutputStream out = new FileOutputStream(tmp)) {
                    int n;
                    while ((n = zip.read(buffer)) != -1) {
                        entrySize += n; total += n;
                        if (entrySize > BackupConstants.MAX_ENTRY_BYTES || total > BackupConstants.MAX_TOTAL_BYTES)
                            throw new IOException("backup exceeds size limit");
                        out.write(buffer, 0, n);
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            for (File file : staged.values()) file.delete();
            throw e;
        }
        try {
            if (staged.size() != BackupConstants.ALL_FILES.length) throw new IOException("missing entries");
            File metadata = staged.get(BackupConstants.METADATA);
            if (metadata.length() > 1024 * 1024) throw new IOException("metadata too large");
            int version = BackupJson.requireInt(BackupJson.readObject(readAll(metadata)), "format_version");
            if (version != BackupConstants.FORMAT_VERSION) throw new IOException("unsupported backup version");
            File manifestFile = staged.get(BackupConstants.MANIFEST);
            if (manifestFile.length() > 1024 * 1024) throw new IOException("manifest too large");
            Map<String, Object> manifest = BackupJson.readObject(readAll(manifestFile));
            Map<String, Object> files = BackupJson.requireObject(manifest.get("files"), "files");
            Map<String, String> hashes = new LinkedHashMap<>();
            for (String name : BackupConstants.CONTENT_FILES) {
                File file = staged.get(name);
                Object item = files.get(name);
                if (!(item instanceof Map)) throw new IOException("missing manifest entry");
                Map<String, Object> spec = BackupJson.castObject(item);
                long size = BackupJson.requireLong(spec.get("size"), "size");
                String expected = BackupJson.requireString(spec.get("sha256"), "sha256");
                String actual = sha256(file);
                if (size != file.length() || !expected.equals(actual))
                    throw new IOException("checksum mismatch: " + name);
                hashes.put(name, expected);
            }
            for (String name : BackupConstants.CONTENT_FILES) {
                File target = new File(dir, name);
                if (target.exists() && !target.delete()) throw new IOException("cannot replace backup file");
                if (!staged.get(name).renameTo(target)) throw new IOException("cannot commit backup file");
            }
            return hashes;
        } catch (IOException | RuntimeException e) {
            for (String name : BackupConstants.CONTENT_FILES) new File(dir, name).delete();
            throw e;
        } finally {
            for (File file : staged.values()) file.delete();
        }
    }

    private static byte[] readAll(File file) throws IOException {
        try (FileInputStream in = new FileInputStream(file)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[8192]; int n;
            while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
            return out.toByteArray();
        }
    }

    public static String sha256FileBytes(byte[] bytes) throws IOException {
        try { return sha256(bytes); }
        catch (Exception e) { throw new IOException("SHA-256 unavailable", e); }
    }

    private static String sha256(byte[] bytes) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        StringBuilder s = new StringBuilder();
        for (byte b : digest.digest(bytes)) s.append(String.format(java.util.Locale.US, "%02x", b & 255));
        return s.toString();
    }

    public static String sha256(File file) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (FileInputStream in = new FileInputStream(file)) {
                byte[] buffer = new byte[8192]; int n;
                while ((n = in.read(buffer)) != -1) digest.update(buffer, 0, n);
            }
            StringBuilder s = new StringBuilder();
            for (byte b : digest.digest()) s.append(String.format(java.util.Locale.US, "%02x", b & 255));
            return s.toString();
        } catch (Exception e) { throw new IOException("SHA-256 unavailable", e); }
    }
}
