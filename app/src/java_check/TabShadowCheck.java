import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** Tab 去掉系统默认投影的回归门禁。 */
public class TabShadowCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    private static String src(String p) throws Exception {
        return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    public static void main(String[] args) throws Exception {
        String xml = src("app/src/main/res/layout/activity_main.xml");
        String drawable = src("app/src/main/res/drawable/bg_tab_active.xml");
        String main = src("app/src/main/java/com/example/c2monitor/MainActivity.java");

        int tabs = xml.split("@\\+id/tab(Live|History|Stats)", -1).length - 1;
        int styled = xml.split("Widget.C2Monitor.Navigation", -1).length - 1;
        check(tabs >= 3 && styled >= 3,
                "all three tabs use the shared flat navigation style");
        String style = src("app/src/main/res/values/ui_components.xml");
        check(style.contains("stateListAnimator\">@null") && style.contains("elevation\">0dp"),
                "shared navigation style disables stateListAnimator and elevation");
        check(main.contains("setActivated(active)"),
                "active tab state drives the rounded selector");
        System.out.println("ALL PASS");
    }
}
