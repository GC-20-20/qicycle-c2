import com.example.c2monitor.data.DbContract;

/** P1 数据库契约检查：schema 字段与用户裁剪一致。 */
public class DbContractCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }

    public static void main(String[] args) {
        check(DbContract.DB_VERSION == 5, "schema is v5");
        check(DbContract.CREATE_RIDES.contains("uuid TEXT NOT NULL UNIQUE"), "rides has a unique permanent UUID");
        check(DbContract.CREATE_RIDES.contains("content_hash TEXT"), "rides has a content hash");
        check(DbContract.CREATE_RIDES.contains("distance_source"), "rides has distance_source");
        check(DbContract.CREATE_RIDES.contains("moving_ms"), "rides has moving_ms");
        check(DbContract.CREATE_RIDES.contains("avg_moving_kmh"), "rides has avg_moving_kmh");
        check(DbContract.CREATE_RIDES.contains("max_speed_kmh"), "rides has max_speed_kmh");
        check(!DbContract.CREATE_RIDES.contains("calories"), "no calories column (G9 deleted)");
        check(!DbContract.CREATE_RIDES.contains("load_score"), "no load_score column (G15 deleted)");
        check(!DbContract.CREATE_RIDES.contains("weight"), "no weight column (G7 deleted)");
        check(DbContract.CREATE_SAMPLES.contains("lat") && DbContract.CREATE_SAMPLES.contains("lng"), "samples have lat/lng");
        check(DbContract.CREATE_SAMPLES.contains("is_moving"), "samples have is_moving");
        check(DbContract.CREATE_STATE.contains("key") && DbContract.CREATE_STATE.contains("value"), "app_state is key/value store (holds active_ride_id at runtime)");
        System.out.println("ALL PASS");
    }
}
