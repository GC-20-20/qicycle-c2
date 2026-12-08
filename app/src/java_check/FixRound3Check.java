import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** 第三轮反馈四项修复的源码门禁。 */
public class FixRound3Check {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    private static String src(String p) throws Exception {
        return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    public static void main(String[] args) throws Exception {
        String svc = src("app/src/main/java/com/example/c2monitor/service/RideRecorderService.java");
        String main = src("app/src/main/java/com/example/c2monitor/MainActivity.java");
        String summary = src("app/src/main/java/com/example/c2monitor/ui/RideSummaryActivity.java");
        String summaryXml = src("app/src/main/res/layout/activity_ride_summary.xml");
        String manifest = src("app/src/main/AndroidManifest.xml");
        String exporter = src("app/src/main/java/com/example/c2monitor/ui/RideExporter.java");

        // 1. GPS：发现车辆就预热，早于正式记录；无车待机不定位。
        check(svc.contains("prepareForVehicle();") && svc.contains("refreshGpsDemand(false);"),
                "GPS is prepared on vehicle discovery before recording confirmation");
        check(svc.contains("EXTRA_GPS_LAT") && svc.contains("EXTRA_GPS_LNG")
                && svc.contains("EXTRA_GPS_READY"), "service reports coordinates and readiness");
        check(svc.contains("EXTRA_GPS_ACCURACY"), "service reports accuracy again for display");
        check(!svc.contains("EXTRA_GPS_FIX"), "old boolean GPS fix flag removed");
        check(svc.contains("GpsStatus.trackAcceptable"), "service applies strict filter for track only");
        check(main.contains("GpsStatus.display"), "live UI uses shared GPS display formatter");

        // 2. 文件导出：真实文件 + ContentProvider 分享，不再复制到剪贴板。
        check(!main.contains("ClipboardManager") && !summary.contains("ClipboardManager"),
                "clipboard export removed from both activities");
        check(exporter.contains("FileOutputStream"), "exporter writes a real file");
        check(exporter.contains("Intent.ACTION_SEND") && exporter.contains("FLAG_GRANT_READ_URI_PERMISSION"),
                "exporter shares file via system intent");
        check(manifest.contains(".ui.ExportFileProvider"), "ExportFileProvider registered");

        // 3. 导出按钮只在总结页，历史页保持整洁。
        check(summaryXml.contains("btnExportCsv") && summaryXml.contains("btnExportGpx"),
                "summary has CSV and GPX export buttons");
        check(!main.contains("导出 CSV") && !main.contains("导出 GPX"),
                "history rows no longer have export buttons");

        // 4. 滑动：在 Activity 层分发，避免子 View 消费 touch。
        check(main.contains("dispatchTouchEvent"), "swipe handled at activity level");
        check(main.contains("swipeDetector.onTouchEvent(ev)"), "gesture detector receives all touches");

        System.out.println("ALL PASS");
    }
}
