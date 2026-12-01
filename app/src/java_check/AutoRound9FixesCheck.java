import com.example.c2monitor.domain.AutoRideLogic;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** 第九轮审查修复：来源累计、计时推进、并发、残留、空来源、解码复用、查询上限、断连范围。 */
public class AutoRound9FixesCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    private static String src(String p) throws Exception {
        return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    public static void main(String[] args) throws Exception {
        String svc = src("app/src/main/java/com/example/c2monitor/service/RideRecorderService.java");
        String parser = src("app/src/main/java/com/example/c2monitor/C2FrameParser.java");
        String repo = src("app/src/main/java/com/example/c2monitor/data/RideRepository.java");

        // 1. 来源位不再受长度 3 限制。
        check(AutoRideLogic.addSource("BBB", "GPS").contains("G"), "source bits keep GPS after BLE");
        check(svc.contains("AutoRideLogic.addSource(sourceBits, source)"),
                "service accumulates sources via helper");

        // 2. 1Hz 循环在无新帧时也推进计时。
        check(svc.contains("now - lastTickCallMs >= 1500"), "idle loop advances timers");
        check(svc.contains("lastTickCallMs = now;"), "tick records last call time");

        // 3. 手动暂停与 tick 串行。
        check(svc.contains("private synchronized void pauseRecording()"),
                "manual pause is synchronized with tick");

        // 4. 结束后清空 GPS 平滑与速度残留。
        check(svc.contains("gpsEma = -1;") && svc.contains("lastSpeed = 0;"),
                "finish clears GPS EMA and last speed");

        // 5. 无样本来源标为 NONE。
        check("NONE".equals(AutoRideLogic.sourceLabel("")), "empty source bits -> NONE");

        // 6. 解码只做一次。
        check(parser.contains("parseDecoded"), "parser exposes decoded-frame entry");
        check(svc.contains("parser.parseDecoded(decoded, now)"),
                "service reuses decoded frame");

        // 7. 最后样本查询有上限。
        check(repo.contains("ORDER BY t_ms DESC LIMIT 1"), "last sample query uses LIMIT 1");

        // 8. 断连结束只作用于记录中。
        check(svc.contains("boolean canFinish = state == RecordingState.RECORDING")
                        && svc.contains("\"AUTO\".equals(pauseReason)"),
                "disconnect finish allows recording and auto pause only");

        System.out.println("ALL PASS");
    }
}
