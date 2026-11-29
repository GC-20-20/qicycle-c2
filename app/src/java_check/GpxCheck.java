import com.example.c2monitor.ui.GpxWriter;
import java.util.Arrays;
import java.util.List;

/** P3 GPX 生成检查。 */
public class GpxCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    public static void main(String[] args) {
        List<GpxWriter.Point> pts = Arrays.asList(
            new GpxWriter.Point(30.0, 120.0, 1000L),
            new GpxWriter.Point(30.001, 120.001, 2000L));
        String xml = GpxWriter.build("2026-11-29T14:00:00Z", pts);
        check(xml.contains("<?xml"), "xml declaration");
        check(xml.contains("<trkpt lat=\"30.000000\" lon=\"120.000000\">"), "trkpt lat/lon");
        check(xml.contains("<time>1970-01-01T00:00:01Z</time>"), "time from epoch ms");
        check(xml.trim().endsWith("</gpx>"), "closing tag");
        System.out.println("ALL PASS");
    }
}
