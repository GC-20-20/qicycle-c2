package com.example.c2monitor.backup;

import java.util.Map;

/** 按 UUID + 内容哈希分类；数字 ID 与开始时间不参与判重。 */
public final class BackupMergePlan {
    private final boolean[] duplicates, conflicts;
    private BackupMergePlan(boolean[] duplicates, boolean[] conflicts) {
        this.duplicates = duplicates; this.conflicts = conflicts;
    }
    public static BackupMergePlan classify(String[] uuids, String[] hashes,
            Map<String, String> existing, BackupModels.ImportDecisions ignored) {
        boolean[] duplicates = new boolean[uuids.length], conflicts = new boolean[uuids.length];
        for (int i = 0; i < uuids.length; i++) {
            String current = existing.get(uuids[i]);
            if (current == null) continue;
            if (current.equals(hashes[i])) duplicates[i] = true;
            else conflicts[i] = true;
        }
        return new BackupMergePlan(duplicates, conflicts);
    }
    public static final class Item {
        public final boolean duplicate, conflict;
        Item(boolean duplicate, boolean conflict) { this.duplicate = duplicate; this.conflict = conflict; }
    }
    public static Item classifyItem(String uuid, String hash, Map<String, String> existing) {
        String current = existing.get(uuid);
        if (current == null) return new Item(false, false);
        return new Item(current.equals(hash), !current.equals(hash));
    }
    public boolean isDuplicate(int index) { return duplicates[index]; }
    public boolean isConflict(int index) { return conflicts[index]; }
    public boolean shouldImport(int index, BackupModels.ImportDecisions decisions) {
        if (duplicates[index]) return decisions.duplicates == BackupModels.CopyMode.COPY;
        if (conflicts[index]) return decisions.conflicts == BackupModels.CopyMode.COPY;
        return true;
    }
}
