import com.example.c2monitor.backup.BackupConstants;
import com.example.c2monitor.backup.BackupZip;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** ZIP 固定条目、哈希校验与解压安全；用真实 ZIP 字节测试，不依赖 Android。 */
public class BackupZipCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }

    private static byte[] zip(Map<String, byte[]> files) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(bytes)) {
            for (Map.Entry<String, byte[]> e : files.entrySet()) {
                out.putNextEntry(new ZipEntry(e.getKey()));
                out.write(e.getValue()); out.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    private static Map<String, byte[]> valid() throws Exception {
        Map<String, byte[]> files = new LinkedHashMap<>();
        files.put(BackupConstants.METADATA, "{\"format_version\":1}".getBytes(StandardCharsets.UTF_8));
        files.put(BackupConstants.DATABASE, new byte[]{1, 2, 3});
        files.put(BackupConstants.SETTINGS, "{}".getBytes(StandardCharsets.UTF_8));
        files.put(BackupConstants.MANIFEST, "{}".getBytes(StandardCharsets.UTF_8));
        return files;
    }

    private static String sha(byte[] bytes) throws Exception {
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(bytes);
        StringBuilder s = new StringBuilder();
        for (byte b : hash) s.append(String.format(java.util.Locale.US, "%02x", b & 255));
        return s.toString();
    }

    private static String manifest(Map<String, byte[]> files) throws Exception {
        StringBuilder json = new StringBuilder("{\"files\":{");
        boolean first = true;
        for (String name : BackupConstants.CONTENT_FILES) {
            if (!first) json.append(',');
            first = false;
            json.append('"').append(name).append("\":{\"size\":").append(files.get(name).length)
                    .append(",\"sha256\":\"").append(sha(files.get(name))).append("\"}");
        }
        return json.append("}}").toString();
    }

    public static void main(String[] args) throws Exception {
        File dir = Files.createTempDirectory("c2-backup-zip-check").toFile();
        try {
            Map<String, byte[]> files = valid();
            files.put(BackupConstants.MANIFEST, manifest(files).getBytes(StandardCharsets.UTF_8));
            Map<String, String> hashes = BackupZip.verifyAndExtract(
                    new ByteArrayInputStream(zip(files)), dir);
            check(hashes.size() == 3, "three content files verified");
            check(sha(files.get(BackupConstants.DATABASE)).equals(hashes.get(BackupConstants.DATABASE)),
                    "returned database SHA-256 matches manifest");
            check(Files.readAllBytes(new File(dir, BackupConstants.DATABASE).toPath())[2] == 3,
                    "verified database bytes extracted");

            byte[] bad = Files.readAllBytes(new File(dir, BackupConstants.DATABASE).toPath());
            bad[0] = 9;
            files.put(BackupConstants.DATABASE, bad);
            expectFailure("tampered content rejected", zip(files), dir);

            files = valid();
            files.put(BackupConstants.MANIFEST, manifest(files).getBytes(StandardCharsets.UTF_8));
            files.put("../escape", new byte[]{1});
            expectFailure("path traversal rejected", zip(files), dir);

            files = valid();
            files.put(BackupConstants.MANIFEST, manifest(files).getBytes(StandardCharsets.UTF_8));
            files.put("unexpected.txt", new byte[]{1});
            expectFailure("unexpected entry rejected", zip(files), dir);

            // Java ZipOutputStream 拒绝写重复名，因此手工构造两个同名 stored 条目。
            byte[] name = BackupConstants.METADATA.getBytes(StandardCharsets.UTF_8);
            java.io.ByteArrayOutputStream raw = new java.io.ByteArrayOutputStream();
            java.io.ByteArrayOutputStream central = new java.io.ByteArrayOutputStream();
            CRC32 crc = new CRC32(); crc.update(1);
            for (byte value : new byte[]{1, 2}) {
                raw.write(header(30, 0x50, 0x4b, 0x03, 0x04)); writeShort(raw,20); writeShort(raw,0);
                writeShort(raw,0); writeShort(raw,0); writeShort(raw,0); writeInt(raw,(int) crc.getValue());
                writeInt(raw,1); writeInt(raw,1); writeShort(raw,name.length); writeShort(raw,0);
                raw.write(name); raw.write(value);
                central.write(header(46, 0x50, 0x4b, 0x01, 0x02)); writeShort(central,20); writeShort(central,20);
                writeShort(central,0); writeShort(central,0); writeShort(central,0); writeInt(central,(int) crc.getValue());
                writeInt(central,1); writeInt(central,1); writeShort(central,name.length); writeShort(central,0);
                writeShort(central,0); writeShort(central,0); writeShort(central,0); writeInt(central,0); writeInt(central,0);
                central.write(name);
            }
            int centralSize = central.size();
            raw.write(central.toByteArray());
            int centralOffset = raw.size() - centralSize;
            raw.write(header(22, 0x50, 0x4b, 0x05, 0x06)); writeShort(raw,0); writeShort(raw,0);
            writeShort(raw,2); writeShort(raw,2); writeInt(raw,centralSize); writeInt(raw,centralOffset); writeShort(raw,0);
            expectFailure("duplicate entry rejected", raw.toByteArray(), dir);

            files = valid();
            files.put(BackupConstants.MANIFEST, "{\"format_version\":2}".getBytes(StandardCharsets.UTF_8));
            expectFailure("future format version rejected", zip(files), dir);
        } finally {
            File[] children = dir.listFiles();
            if (children != null) for (File f : children) Files.deleteIfExists(f.toPath());
            Files.deleteIfExists(dir.toPath());
        }
        System.out.println("ALL PASS");
    }

    private static byte[] header(int size, int... values) {
        byte[] bytes = new byte[size];
        for (int i = 0; i < values.length; i++) bytes[i] = (byte) values[i];
        return bytes;
    }

    private static void writeShort(java.io.OutputStream out, int value) throws Exception {
        out.write(value & 255); out.write((value >>> 8) & 255);
    }

    private static void writeInt(java.io.OutputStream out, int value) throws Exception {
        writeShort(out, value & 65535); writeShort(out, (value >>> 16) & 65535);
    }

    private static void expectFailure(String name, byte[] zip, File dir) throws Exception {
        try {
            BackupZip.verifyAndExtract(new ByteArrayInputStream(zip), dir);
            throw new AssertionError("FAIL: " + name);
        } catch (java.io.IOException expected) {
            System.out.println("PASS: " + name);
        }
    }
}
