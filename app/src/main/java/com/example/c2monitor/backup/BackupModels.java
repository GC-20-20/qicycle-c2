package com.example.c2monitor.backup;

import java.util.LinkedHashMap;
import java.util.Map;

/** 备份与导入过程中传递的不可变快照值。 */
public final class BackupModels {
    private BackupModels() {}

    public static final class ExportOptions {
        public final boolean includeVehicle, includeLanguage, includeAutoRecord;
        public ExportOptions(boolean includeVehicle, boolean includeLanguage, boolean includeAutoRecord) {
            this.includeVehicle = includeVehicle; this.includeLanguage = includeLanguage;
            this.includeAutoRecord = includeAutoRecord;
        }
    }

    public static final class ExportResult {
        public final int rideCount, sampleCount;
        public ExportResult(int rideCount, int sampleCount) { this.rideCount = rideCount; this.sampleCount = sampleCount; }
    }

    public static final class Settings {
        public String vehicleName, vehicleModel, vehicleAddress, language;
        public Boolean autoRecord;
        public Map<String, Object> toMap() {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("vehicle_name", vehicleName); out.put("vehicle_model", vehicleModel);
            out.put("vehicle_address", vehicleAddress); out.put("language", language);
            out.put("auto_record", autoRecord); return out;
        }
        public static Settings fromMap(Map<String, Object> map) throws java.io.IOException {
            Settings s = new Settings();
            s.vehicleName = optionalString(map.get("vehicle_name"));
            s.vehicleModel = optionalString(map.get("vehicle_model"));
            s.vehicleAddress = optionalString(map.get("vehicle_address"));
            s.language = optionalString(map.get("language"));
            if (map.get("auto_record") instanceof Boolean) s.autoRecord = (Boolean) map.get("auto_record");
            return s;
        }
        private static String optionalString(Object value) throws java.io.IOException {
            return value == null ? null : BackupJson.requireString(value, "setting");
        }
    }

    public static final class BackupSummary {
        public String backupId, appVersion;
        public long exportedAt, databaseVersion;
        public int rideCount, sampleCount, duplicateCount, conflictCount, newCount;
        public Settings settings;
        public java.io.File directory; // 已校验的 App 私有快照目录，仅供导入流程内部使用
    }

    public enum CopyMode { SKIP, COPY }
    public static final class ImportDecisions {
        public CopyMode duplicates = CopyMode.SKIP, conflicts = CopyMode.SKIP;
        public boolean useBackupVehicle, useBackupLanguage, useBackupAutoRecord;
    }

    public static final class ImportResult {
        public int addedRides, addedSamples, skippedDuplicates, skippedConflicts, copiedRides, settingsApplied;
    }
}
