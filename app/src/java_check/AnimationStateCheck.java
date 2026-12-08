import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** 首页动画状态门禁：状态由动画表达，直连回连使用单独文案。 */
public class AnimationStateCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    private static String src(String p) throws Exception {
        return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    public static void main(String[] args) throws Exception {
        String view = src("app/src/main/java/com/example/c2monitor/ui/ScanIndicatorView.java");
        String main = src("app/src/main/java/com/example/c2monitor/MainActivity.java");
        String svc = src("app/src/main/java/com/example/c2monitor/service/RideRecorderService.java");
        String live = src("app/src/main/res/layout/fragment_live.xml");
        String zh = src("app/src/main/res/values/strings.xml");
        String en = src("app/src/main/res/values-en/strings.xml");

        // 四态动画：扫描扩散、连接加速、连上收束、空闲静止。
        check(view.contains("enum Phase { IDLE, SCANNING, CONNECTING, CONNECTED }"),
                "animation defines four explicit phases");
        check(view.contains("CONNECT_PERIOD_MS") && view.contains("phase == Phase.CONNECTING"),
                "connecting phase speeds up the rings");
        check(live.contains("280dp"),
                "animation is enlarged to 280dp");
        check(view.contains("startCollapse()") && view.contains("CONNECTED"),
                "connected phase collapses the rings once");
        check(view.contains("onVisibilityChanged") && view.contains("onWindowVisibilityChanged")
                        && view.contains("onDetachedFromWindow"),
                "animation pauses when hidden or detached");

        // STATUS 事件同时驱动动画和动画下方的文字。
        String statusCase = main.substring(main.indexOf("case RideRecorderService.EVENT_STATUS:"),
                main.indexOf("case \"log\":"));
        check(statusCase.contains("scanIndicator.setPhase(phaseForStatus(statusText))")
                        && statusCase.contains("tvStatus.setText(statusText)"),
                "home maps status text to animation and shows it under the animation");
        check(live.contains("tvStatus") && !live.contains("tvStatusDot")
                        && !live.contains("live_idle_hint"),
                "status text sits under the animation without a separate status card");

        // 无车时持续扫描；仅发现广播后进入连接状态，避免无车也显示“连接中”。
        String reconnect = svc.substring(svc.indexOf("private final Runnable reconnectRunnable"),
                svc.indexOf("private final Runnable connectTimeoutRunnable"));
        check(reconnect.contains("startBle();") && !reconnect.contains("getRemoteDevice")
                        && svc.contains("emitStatus(lstr(R.string.st_scanning))"),
                "absent bound bike stays in the scanning phase");
        check(zh.contains("st_reconnecting_direct") && zh.contains("正在回连已绑定的车辆")
                        && en.contains("st_reconnecting_direct") && en.contains("Reconnecting to the bound bike"),
                "direct reconnect text is localized");
        String phaseFn = main.substring(main.indexOf("private com.example.c2monitor.ui.ScanIndicatorView.Phase phaseForStatus"),
                main.indexOf("实时速度允许的字号阶梯"));
        check(phaseFn.contains("st_reconnecting_direct") && phaseFn.contains("Phase.CONNECTING"),
                "direct reconnect maps to the connecting animation phase");

        System.out.println("ALL PASS");
    }
}
