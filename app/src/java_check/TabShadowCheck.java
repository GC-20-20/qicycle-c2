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
        int noAnim = xml.split("android:stateListAnimator=\"@null\"", -1).length - 1;
        int flat = xml.split("android:elevation=\"0dp\"", -1).length - 1;
        check(tabs >= 3 && noAnim >= 3 && flat >= 3,
                "all three tabs disable stateListAnimator and elevation");
        check(drawable.contains("<padding"), "active drawable has padding so label stays clear of rounded edge");
        check(main.contains("setBackgroundResource(R.drawable.bg_tab_active)"),
                "active tab still uses the rounded drawable");
        System.out.println("ALL PASS");
    }
}
