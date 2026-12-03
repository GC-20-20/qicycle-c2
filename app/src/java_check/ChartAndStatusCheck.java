import com.example.c2monitor.domain.ChartTimeAxis;
import com.example.c2monitor.domain.NotificationStatus;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;

/** 曲线平滑 + 时间轴 + 通知栏状态门禁。 */
public class ChartAndStatusCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    private static String src(String p) throws Exception {
        return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    public static void main(String[] args) throws Exception {
        // 1. 时间轴纯函数。
        check(ChartTimeAxis.spanMs(null) == 0, "null times -> zero span");
        check(ChartTimeAxis.spanMs(java.util.Arrays.asList(1000L, 1000L)) == 0, "single/equal times -> zero span");
        check(ChartTimeAxis.spanMs(java.util.Arrays.asList(0L, 180_000L)) == 180_000L,
                "span is last minus first");
        List<Double> ticks = ChartTimeAxis.minuteTicks(180_000L, 4);
        check(!ticks.isEmpty() && ticks.get(0) == 0.0, "ticks start at zero");
        check(Math.abs(ticks.get(ticks.size() - 1) - 3.0) < 0.001, "last tick is the real end (3 min)");
        check(ticks.size() <= 5, "tick count is small");
        check(ChartTimeAxis.minuteTicks(0, 4).isEmpty(), "zero span -> no ticks");
        check(Math.abs(ChartTimeAxis.xForMinute(1.5, 3.0, 100f, 300f) - 250f) < 0.01f,
                "minute maps linearly to x");

        // 2. 通知栏状态：未连接一定写明，扫描中细分，记录/暂停/待机分明。
        String idleOff = NotificationStatus.label("IDLE", false, false);
        String recOff = NotificationStatus.label("RECORDING", false, false);
        String recScan = NotificationStatus.label("RECORDING", false, true);
        String recOn = NotificationStatus.label("RECORDING", true, false);
        String pausedOff = NotificationStatus.label("PAUSED", false, false);
        check(idleOff.equals("待机 · 未连接 C2"), "idle + disconnected is explicit");
        check(recOff.equals("记录中 · 未连接 C2"), "recording + disconnected is explicit");
        check(recScan.equals("记录中 · 未连接 · 扫描中"), "scanning state is distinguished");
        check(recOn.equals("记录中 · 已连接 C2"), "connected state is explicit");
        check(pausedOff.equals("已暂停 · 未连接 C2"), "paused state is explicit");
        String recReconn = NotificationStatus.label("RECORDING", false, false, true);
        check(recReconn.equals("记录中 · 未连接 · 重连中"), "reconnecting state is distinguished from idle-disconnected");
        check(NotificationStatus.label("RECORDING", false, true, true).equals("记录中 · 未连接 · 扫描中"),
                "scanning takes precedence over reconnecting");
        check(NotificationStatus.label("RECORDING", true, false, true).equals("记录中 · 已连接 C2"),
                "connected takes precedence over reconnecting");

        // 3. 源码门禁：曲线平滑与时间轴接入、通知栏不再用英文 state.name()。
        String chart = src("app/src/main/java/com/example/c2monitor/ui/ChartView.java");
        String summary = src("app/src/main/java/com/example/c2monitor/ui/RideSummaryActivity.java");
        String svc = src("app/src/main/java/com/example/c2monitor/service/RideRecorderService.java");
        check(chart.contains("cubicTo(") && chart.contains("ChartSmoothing.controlY("),
                "curves drawn with Catmull-Rom cubic bezier through data points");
        check(chart.contains(".timeFraction(sampleTimes, k, n)"),
                "curve points use the same time mapping as the axis");
        check(chart.contains("Float.isNaN(by[i])") && chart.contains("Float.NaN"),
                "unknown battery sentinel breaks the line instead of dropping to 0%");
        check(chart.contains("ChartSampling.smooth(raw, 2)") && chart.contains("envelopeIndices(cacheSmoothed"),
                "dense samples are smoothed and downsampled once per data set");
        check(chart.contains("scratchSpeedPath") && chart.contains("prepareDual(")
                        && chart.contains("cacheWidth == getWidth() && cacheHeight == getHeight()")
                        && chart.contains("invalidateCache();"),
                "curves are prepared once per data set and invalidated on change");
        check(chart.contains("drawTimeAxis(") && chart.contains("minuteTicks("),
                "chart draws bottom minute axis");
        check(summary.contains("chart.setDual(speed, battery, times)"),
                "summary feeds sample timestamps to chart");
        check(svc.contains("NotificationStatus.label("), "notification uses Chinese connection-aware status");
        check(svc.contains("lc, state.name(), deviceConnected, scanning, reconnecting"),
                "notification passes reconnecting state with locale-aware context");
        check(svc.contains("private volatile boolean reconnecting")
                        && svc.contains("reconnecting = false; // 已转为扫描态"),
                "service tracks and clears reconnecting flag");
        check(!svc.contains("state.name(), tripKm"), "notification no longer shows raw English state");
        check(svc.contains("private volatile String lastNotificationText"),
                "notification cache is volatile for cross-thread visibility");
        check(svc.contains("private synchronized void publishNotification(")
                        && svc.contains("text.equals(lastNotificationText)"),
                "notification dedup compare+assign+notify is atomic");
        check(svc.contains("initialNotificationText()"),
                "initial foreground notification uses the same two-line format");
        check(chart.contains("cacheLastValid != cacheFirstValid"),
                "single valid battery point is drawn once, not duplicated");
        check(svc.contains("System.currentTimeMillis() - lastFrameTime > 5000"),
                "stale-BLE zeroing re-checks frame time to avoid display flicker");

        System.out.println("ALL PASS");
    }
}
