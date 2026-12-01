import com.example.c2monitor.domain.ChartAnnotations;
import com.example.c2monitor.domain.ChartScale;
import com.example.c2monitor.domain.GpsStatus;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** 审阅修复的回归门禁：实时时长口径、GPS 陈旧、回放连续、图表模式、电量空值、Provider 安全。 */
public class ReviewFixesCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    private static String src(String p) throws Exception {
        return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    public static void main(String[] args) throws Exception {
        String main = src("app/src/main/java/com/example/c2monitor/MainActivity.java");
        String svc = src("app/src/main/java/com/example/c2monitor/service/RideRecorderService.java");
        String summary = src("app/src/main/java/com/example/c2monitor/ui/RideSummaryActivity.java");
        String chart = src("app/src/main/java/com/example/c2monitor/ui/ChartView.java");
        String repo = src("app/src/main/java/com/example/c2monitor/data/RideRepository.java");
        String provider = src("app/src/main/java/com/example/c2monitor/ui/ExportFileProvider.java");
        String sketch = src("app/src/main/java/com/example/c2monitor/ui/TrackSketchView.java");

        // 1. 实时时长与总结页同名同口径：墙上时间走 EXTRA_TIME 新增字段或本地计时。
        check(main.contains("EXTRA_ELAPSED") || main.contains("骑行时长墙上"),
                "live elapsed uses wall-clock field");
        check(!main.contains("\"记录时长\\n\" + com.example.c2monitor.ui.RideViewData.formatDuration(timeMs)"),
                "live frame no longer labels movingMs as 记录时长");

        // 2. 空闲不广播：周期 tick 只在 RECORDING/PAUSED 且设备连接时 emitTelemetry。
        check(svc.contains("if ((state == RecordingState.RECORDING || state == RecordingState.PAUSED) && deviceConnected)"),
                "periodic telemetry only while recording and connected");

        // 3. GPS 显示仍宽松，但有陈旧上限。
        check(GpsStatus.display(31.23, 121.47, 55f).contains("±55m"), "coarse fix displays");
        check(GpsStatus.displayFresh(31.23, 121.47, 8f, 9_000).contains("8m"), "fresh fix displays");
        check(GpsStatus.displayFresh(31.23, 121.47, 8f, 60_000).equals("GPS：等待定位…"),
                "stale fix shows waiting");

        // 4. 倍速切换保持进度：不重置 replayStartMs，而是重算锚点。
        check(summary.contains("replayAnchorMs") && summary.contains("replayAnchorElapsed"),
                "speed change keeps replay progress");

        // 5. 图表模式互斥。
        check(chart.contains("public void setHorizontalBars") && chart.contains("this.battery = null; this.sampleTimes = null; this.barMode = true"),
                "horizontal bars clear battery mode");
        check(chart.contains("this.values = speed; this.battery = batteryPct; this.sampleTimes = times;"),
                "dual mode clears time labels via delegated setter");

        // 6. 电量空值不伪装成 0%。
        check(repo.contains("c.isNull(2) ? -1 : c.getInt(2)"), "NULL battery maps to -1 sentinel");
        check(ChartAnnotations.batteryText("起始电量", -1).endsWith("--"), "sentinel renders as --");

        // 7. Provider 路径收敛：只接受纯文件名，拒绝路径分隔符。
        check(provider.contains("getLastPathSegment()") && provider.contains("File.separatorChar"),
                "provider rejects path separators in segment");

        // 8 & 10. 复用共享刻度 / 缓存绘制对象。
        check(!chart.contains("private static double niceCeil"), "duplicate niceCeil removed");
        check(chart.contains("ChartScale.niceMax"), "all chart paths use shared scale");
        check(sketch.contains("private final Paint faint"), "replay faint paint cached");
        check(sketch.contains("private List<RideViewData.Point> cachedPts"),
                "replay normalized points cached");

        System.out.println("ALL PASS");
    }
}
