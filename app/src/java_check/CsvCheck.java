import com.example.c2monitor.ui.CsvWriter;
import java.util.Arrays;

public class CsvCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    public static void main(String[] args) {
        String csv = CsvWriter.build(Arrays.asList(
            new CsvWriter.Row(1000, 12.0, "BLE", 30.1, 120.2, 89, 24, true),
            new CsvWriter.Row(2000, 0.0, "GPS", null, null, 89, 0, false)));
        check(csv.startsWith("time_ms,speed_kmh,speed_source,lat,lng,battery_pct,pulse_raw,is_moving\n"), "csv header");
        check(csv.contains("1000,12.00,\"BLE\",30.100000,120.200000,89,24,1"), "csv moving row");
        check(csv.contains("2000,0.00,\"GPS\",,,89,0,0"), "csv stopped row with empty GPS");
        System.out.println("ALL PASS");
    }
}
