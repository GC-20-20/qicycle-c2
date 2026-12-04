import com.example.c2monitor.domain.StatsTimeline;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/** Exercise visible ordering, month aggregation and local dates without Android dependencies. */
public class StatsTimelineCheck {
    private static final TimeZone UTC = TimeZone.getTimeZone("UTC");
    private static long time(String text) throws Exception {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US);
        format.setTimeZone(UTC);
        return format.parse(text).getTime();
    }
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
        System.out.println("PASS: " + message);
    }
    public static void main(String[] args) throws Exception {
        List<StatsTimeline.Entry> rides = new ArrayList<>();
        rides.add(new StatsTimeline.Entry(time("2026-12-31 23:50"), 1000));
        rides.add(new StatsTimeline.Entry(time("2027-01-01 18:30"), 3000));
        rides.add(new StatsTimeline.Entry(time("2027-01-01 08:10"), 2000));
        List<StatsTimeline.Row> rows = StatsTimeline.build(rides, UTC);
        check(rows.size() == 3 && "2027-01-01".equals(rows.get(0).date)
                && "18:30".equals(rows.get(0).time), "latest date and time are first");
        check("08:10".equals(rows.get(1).time) && rows.get(1).distanceKm == 2,
                "same-day rides descend by start time and keep their values");
        check("2026-12-31".equals(rows.get(2).date) && rows.get(2).distanceKm == 1,
                "year boundary is ordered by timestamp, with full year labels");
        check(rides.get(0).distanceM == 1000, "building the timeline does not reorder the input");

        List<StatsTimeline.Entry> many = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            many.add(new StatsTimeline.Entry(time("2026-12-31 20:00") + i * 1000, 1000));
            many.add(new StatsTimeline.Entry(time("2027-01-01 10:00") + i * 1000, 2000));
        }
        check(StatsTimeline.build(many, UTC).size() == 40, "40 rides retain per-ride rows");
        many.add(new StatsTimeline.Entry(time("2026-11-30 12:00"), 500));
        rows = StatsTimeline.build(many, UTC);
        check(rows.size() == 3 && "2027-01".equals(rows.get(0).date)
                && "2026-12".equals(rows.get(1).date) && "2026-11".equals(rows.get(2).date),
                "monthly rows descend across the year boundary even with shuffled input");
        check(rows.get(0).distanceKm == 40 && rows.get(0).rideCount == 20
                && rows.get(1).distanceKm == 20 && rows.get(2).distanceKm == 0.5,
                "monthly totals and ride counts preserve every ride");

        rides.clear();
        rides.add(new StatsTimeline.Entry(time("2026-12-31 18:00"), 1000));
        rows = StatsTimeline.build(rides, TimeZone.getTimeZone("Asia/Shanghai"));
        check("2027-01-01".equals(rows.get(0).date) && "02:00".equals(rows.get(0).time),
                "displayed dates and times use the supplied local timezone");
        rides.clear();
        check(StatsTimeline.build(rides, UTC).isEmpty(), "empty data has no invented rows");
        System.out.println("ALL PASS");
    }
}
