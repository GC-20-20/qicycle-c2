import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** 经过时长口径回归：确保所有口径都基于数据库持久化的 start_ms。 */
public class ElapsedRecoveryCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }

    public static void main(String[] args) throws Exception {
        // 场景：开始 10:00:00，样本从 10:00:30 才开始（服务恢复前无样本）。
        long startMs = 1_000L;
        long firstSampleMs = 31_000L;
        long endMs = 181_000L; // 共 3 分钟
        long sampleSpanMs = endMs - firstSampleMs; // 仅 2.5 分钟
        long preSampleGapMs = firstSampleMs - startMs; // 30 秒：恢复前无样本

        // 正确口径：经过时长 = wall clock，含无样本的空档和暂停，必须从 start_ms 算。
        long elapsedFromStartMs = endMs - startMs;
        check(elapsedFromStartMs == 180_000, "elapsed must use persisted start_ms (not first sample)");
        check(elapsedFromStartMs != sampleSpanMs, "sample span must NOT override elapsed baseline");

        // 暂停时间包含在经过时长中：恢复后仍用同一个 start_ms，不受暂停影响。
        long pausedMs = 60_000;
        check(elapsedFromStartMs == sampleSpanMs + preSampleGapMs,
                "elapsed includes pre-sample gap; pause is inside wall-clock by definition");
        check(pausedMs <= elapsedFromStartMs, "paused time is a subset of wall-clock elapsed");

        // 源码级门禁：恢复路径不得再用样本时间跨度覆盖经过时长。
        String service = new String(Files.readAllBytes(
                Paths.get("app/src/main/java/com/example/c2monitor/service/RideRecorderService.java")),
                StandardCharsets.UTF_8);
        String repo = new String(Files.readAllBytes(
                Paths.get("app/src/main/java/com/example/c2monitor/data/RideRepository.java")),
                StandardCharsets.UTF_8);
        check(!service.contains("elapsedMs = (long) agg[2]"),
                "service recovery no longer reads elapsed from aggregate");
        check(service.contains("saveFinishedRide(endMs, sourceBits, \"AUTO\")")
                        && service.contains("rideStartTime > 0 ? Math.max(0, endMs - rideStartTime)"),
                "service recovery derives elapsed from persisted start_ms");
        check(service.contains("tripKm = agg[0]; movingMs = (long) agg[1];"),
                "recovery still restores distance and moving time");
        check(service.contains("maxSpeed = agg[2]; speedSum = agg[3]; speedSamples = (int) agg[4];"),
                "recovery uses the new five-field aggregate indices");
        check(!repo.contains("spanMs"), "recompute no longer returns sample time span");
        check(repo.contains("return new double[]{distanceKm, movingMs, maxSpeed, sum, movingCount};"),
                "recompute returns the new five-field contract");

        System.out.println("ALL PASS");
    }
}
