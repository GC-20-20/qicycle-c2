import com.example.c2monitor.backup.BackupArchive;
import com.example.c2monitor.backup.BackupConstants;
import com.example.c2monitor.backup.BackupJson;
import com.example.c2monitor.backup.BackupModels;
import com.example.c2monitor.backup.BackupZip;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Map;

/** 备份写入器生成标准 ZIP，清单与实际文件完全一致。 */
public class BackupArchiveCheck {
    private static void check(boolean value, String name) {
        if (!value) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    public static void main(String[] args) throws Exception {
        File dir = Files.createTempDirectory("c2-archive-check").toFile();
        try {
            File db = new File(dir, "input.db");
            Files.write(db.toPath(), new byte[]{4, 5, 6});
            BackupModels.Settings settings = new BackupModels.Settings();
            settings.vehicleAddress = "AA:BB:CC:DD:EE:FF"; settings.vehicleName = "C2";
            settings.vehicleModel = "C2/EC2"; settings.language = "zh"; settings.autoRecord = true;
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            BackupArchive.writeSnapshot(db, settings, "backup-test", 1234L, 5, "1.0", 7, 100, bytes);
            check(bytes.size() > 0, "archive written");
            Map<String, String> hashes = BackupZip.verifyAndExtract(new ByteArrayInputStream(bytes.toByteArray()), dir);
            check(hashes.size() == 3, "archive has three verified content files");
            Map<String, Object> metadata = BackupJson.readObject(Files.readAllBytes(
                    new File(dir, BackupConstants.METADATA).toPath()));
            check(BackupJson.requireInt(metadata, "ride_count") == 7, "metadata preserves ride count");
            check(BackupJson.requireInt(metadata, "sample_count") == 100, "metadata preserves sample count");
            Map<String, Object> saved = BackupJson.readObject(Files.readAllBytes(
                    new File(dir, BackupConstants.SETTINGS).toPath()));
            check("AA:BB:CC:DD:EE:FF".equals(saved.get("vehicle_address")), "vehicle identity included");
            check(Boolean.TRUE.equals(saved.get("auto_record")), "auto-record setting included");
            check(Files.readAllBytes(new File(dir, BackupConstants.DATABASE).toPath())[0] == 4,
                    "database snapshot bytes preserved");
            BackupModels.Settings restored = BackupModels.Settings.fromMap(saved);
            check("C2".equals(restored.vehicleName), "settings round trip");
        } finally {
            File[] files = dir.listFiles(); if (files != null) for (File f : files) Files.deleteIfExists(f.toPath());
            Files.deleteIfExists(dir.toPath());
        }
        System.out.println("ALL PASS");
    }
}
