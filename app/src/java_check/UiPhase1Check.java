import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** 本阶段 UI 改造的源码级门禁：秒级计时 + 导出移到历史页。 */
public class UiPhase1Check {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    private static String src(String path) throws Exception {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }

    public static void main(String[] args) throws Exception {
        String main = src("app/src/main/java/com/example/c2monitor/MainActivity.java");
        String live = src("app/src/main/res/layout/fragment_live.xml");
        String strings = src("app/src/main/res/values/strings.xml");

        // 1. 实时计时统一到秒：两处 tvTime 都走 formatDuration，不再自己拼 %02d:%02d。
        int fmt = main.split("RideViewData.formatDuration", -1).length - 1;
        check(fmt >= 3, "live time uses formatDuration in timer tick, frame broadcast and history");
        check(!main.contains("骑行时长\\n%02d:%02d"), "no HH:MM-only formatting left in MainActivity");
        check(strings.contains("00:00:00"), "placeholder shows HH:MM:SS");

        // 2. 导出位置：Live 和历史页都没有导出按钮，统一放在骑行总结页。
        check(!live.contains("btnExport"), "Live layout has no export button");
        check(!main.contains("exportCurrentRideCsv"), "old active-ride-only CSV export removed");
        check(!main.contains("导出 CSV") && !main.contains("导出 GPX"), "history has no export buttons");

        System.out.println("ALL PASS");
    }
}
