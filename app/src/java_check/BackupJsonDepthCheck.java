import com.example.c2monitor.backup.BackupJson;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Untrusted backup JSON must fail with IOException before exhausting the Java stack. */
public class BackupJsonDepthCheck {
    private static String nested(int depth, boolean objects) {
        StringBuilder out = new StringBuilder("{\"value\":");
        for (int i = 0; i < depth; i++) out.append(objects ? "{\"value\":" : "[");
        out.append("0");
        for (int i = 0; i < depth; i++) out.append(objects ? "}" : "]");
        return out.append('}').toString();
    }

    private static void rejects(int depth, boolean objects) throws Exception {
        try {
            BackupJson.readObject(nested(depth, objects).getBytes(StandardCharsets.UTF_8));
            throw new AssertionError("deep JSON accepted");
        } catch (IOException expected) {
            if (!expected.getMessage().contains("depth")) throw expected;
        }
    }

    public static void main(String[] args) throws Exception {
        Map<String, Object> normal = BackupJson.readObject(
                nested(20, false).getBytes(StandardCharsets.UTF_8));
        if (!normal.containsKey("value")) throw new AssertionError("normal nested JSON rejected");
        BackupJson.readObject(nested(20, true).getBytes(StandardCharsets.UTF_8));
        BackupJson.readObject(nested(63, false).getBytes(StandardCharsets.UTF_8));
        BackupJson.readObject(nested(63, true).getBytes(StandardCharsets.UTF_8));
        rejects(64, false);
        rejects(64, true);
        rejects(10000, false);
        rejects(10000, true);
        System.out.println("ALL PASS");
    }
}
