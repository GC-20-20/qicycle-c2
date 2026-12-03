import com.example.c2monitor.ui.RideViewData;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** 记录触发原因门禁：开始/结束方式落库、四种结束路径标注、UI 展示。 */
public class EndReasonCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    private static String src(String p) throws Exception {
        return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    public static void main(String[] args) throws Exception {
        // 1. 标签纯函数：四种组合。
        check("手动开始 · 手动关闭".equals(RideViewData.triggerLabel("MANUAL", "MANUAL")),
                "manual start / manual end label");
        check("自动开启 · 自动关闭".equals(RideViewData.triggerLabel("AUTO", "AUTO")),
                "auto start / auto end label");
        check("自动开启 · 手动关闭".equals(RideViewData.triggerLabel("AUTO", "MANUAL")),
                "auto start / manual end label");
        check("手动开始 · 自动关闭".equals(RideViewData.triggerLabel("MANUAL", "AUTO")),
                "manual start / auto end label");
        check("开始方式未知 · 结束方式未知".equals(RideViewData.triggerLabel(null, null)),
                "missing reasons show unknown, never guess manual");
        check("手动开始 · 结束方式未知".equals(RideViewData.triggerLabel("MANUAL", null)),
                "missing end reason shows unknown only");

        // 2. 数据库 v3 迁移与字段。
        String contract = src("app/src/main/java/com/example/c2monitor/data/DbContract.java");
        String helper = src("app/src/main/java/com/example/c2monitor/data/DbHelper.java");
        String repo = src("app/src/main/java/com/example/c2monitor/data/RideRepository.java");
        check(contract.contains("DB_VERSION = 5"), "schema bumped to v5");
        check(contract.contains("end_reason TEXT NOT NULL DEFAULT 'UNKNOWN'"), "end_reason column defaults to UNKNOWN");
        check(helper.contains("oldVersion < 3") && helper.contains("end_reason"), "v3 migration adds end_reason");
        check(helper.contains("oldVersion < 4")
                        && helper.contains("UPDATE rides SET end_reason = 'UNKNOWN' WHERE end_reason = 'MANUAL'"),
                "v4 one-time migration resets legacy guessed MANUAL to UNKNOWN");
        check(repo.contains("public static String normalizeReason(String value)"),
                "single normalization helper for reason values");
        check("UNKNOWN".equals(com.example.c2monitor.data.RideRepository.normalizeReason(null))
                        && "AUTO".equals(com.example.c2monitor.data.RideRepository.normalizeReason("AUTO"))
                        && "MANUAL".equals(com.example.c2monitor.data.RideRepository.normalizeReason("MANUAL")),
                "normalizeReason preserves AUTO/MANUAL, maps null to UNKNOWN");
        check(repo.contains("v.put(\"end_reason\", normalizeReason(endReason));"),
                "finishRide persists normalized end reason");
        check(repo.contains("\"origin\", \"end_reason\""), "list/detail query includes trigger fields");
        check(repo.contains("insertDebugRide(long startMs, long endMs, long elapsedMs, long movingMs,")
                        && repo.contains("String origin, String endReason"),
                "debug ride insertion takes explicit trigger reasons");

        // 3. 服务四条自动结束路径都传 AUTO，手动结束默认 MANUAL。
        String svc = src("app/src/main/java/com/example/c2monitor/service/RideRecorderService.java");
        check(svc.contains("saveFinishedRide(endMs, sourceBits, \"AUTO\")"), "kill recovery ends AUTO");
        check(svc.split("finishRecording\\(\"AUTO\"\\)", -1).length - 1 >= 3,
                "away / disconnect / auto-stop all end AUTO");
        check(svc.contains("private void finishRecording() {\n        finishRecording(\"MANUAL\");"),
                "plain finishRecording defaults to MANUAL");
        check(svc.contains("ACTION_AUTO_FINISH.equals(a)) finishRecording(\"AUTO\")"),
                "auto-finish confirm button records AUTO, not MANUAL");

        // 4. UI 展示触发原因。
        String main = src("app/src/main/java/com/example/c2monitor/MainActivity.java");
        String summary = src("app/src/main/java/com/example/c2monitor/ui/RideSummaryActivity.java");
        // 列表不再显示触发方式（信息密度低且易挤压），改由详情页承载，仍保证用户可查到。
        check(!main.contains("triggerLabel(this, r.origin, r.endReason)"),
                "history list omits low-value trigger text");
        check(summary.contains("triggerLabel(this, d.origin, d.endReason)"), "summary page shows trigger reason");

        System.out.println("ALL PASS");
    }
}
