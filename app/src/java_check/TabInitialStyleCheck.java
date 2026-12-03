import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** 首屏 tab 样式回归：初始化必须走统一入口，不能只设激活项。 */
public class TabInitialStyleCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    private static String src(String p) throws Exception {
        return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    public static void main(String[] args) throws Exception {
        String main = src("app/src/main/java/com/example/c2monitor/MainActivity.java");
        String xml = src("app/src/main/res/layout/activity_main.xml");

        check(main.contains("showTab(currentTab, liveView)"),
                "onCreate initializes tabs through the unified showTab path");
        check(!main.contains("tabLive.setBackgroundColor"),
                "onCreate no longer styles only the active tab manually");
        check(main.contains("setActivated(active)") && main.contains("setSelected(active)"),
                "active tab uses activated/selected state");
        check(xml.contains("Widget.C2Monitor.Navigation") && xml.contains("@drawable/ic_live"),
                "tab buttons use shared navigation style and icons");
        String selector = new String(Files.readAllBytes(Paths.get("app/src/main/res/drawable/bg_tab_active.xml")),
                StandardCharsets.UTF_8);
        check(selector.contains("state_activated") && selector.contains("state_focused"),
                "navigation selector includes activated and focused states");
        System.out.println("ALL PASS");
    }
}
