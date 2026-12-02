import com.example.c2monitor.backup.BackupMergePlan;
import com.example.c2monitor.backup.BackupModels;

import java.util.HashMap;
import java.util.Map;

/** 判重只看 UUID/内容哈希，不看开始时间或数字 ID。 */
public class BackupMergePlanCheck {
    private static void check(boolean value, String name) {
        if (!value) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    public static void main(String[] args) {
        Map<String, String> existing = new HashMap<>();
        existing.put("uuid-a", "hash-a");
        BackupModels.ImportDecisions skip = new BackupModels.ImportDecisions();
        BackupMergePlan plan = BackupMergePlan.classify(new String[]{"uuid-a", "uuid-b", "uuid-c"},
                new String[]{"hash-a", "hash-b", "hash-x"}, existing, skip);
        check(plan.isDuplicate(0) && !plan.isConflict(0), "same UUID and hash is duplicate");
        check(!plan.isDuplicate(1) && !plan.isConflict(1), "new UUID is imported");
        existing.put("uuid-c", "hash-other");
        plan = BackupMergePlan.classify(new String[]{"uuid-a", "uuid-b", "uuid-c"},
                new String[]{"hash-a", "hash-b", "hash-x"}, existing, skip);
        check(plan.isConflict(2), "same UUID different hash is conflict");
        check(!plan.shouldImport(0, skip), "duplicates skip by default");
        check(!plan.shouldImport(2, skip), "conflicts skip by default");
        check(plan.shouldImport(1, skip), "new ride imports");
        BackupModels.ImportDecisions copy = new BackupModels.ImportDecisions();
        copy.duplicates = BackupModels.CopyMode.COPY;
        copy.conflicts = BackupModels.CopyMode.COPY;
        check(plan.shouldImport(0, copy) && plan.shouldImport(2, copy), "user may copy duplicates and conflicts");
        existing.clear();
        plan = BackupMergePlan.classify(new String[]{"uuid-a"}, new String[]{"hash-a"}, existing, skip);
        check(plan.shouldImport(0, skip), "empty database imports everything");
        check(plan.isDuplicate(0) == false, "same timestamp alone is not duplicate");
        System.out.println("ALL PASS");
    }
}
