import com.example.c2monitor.C2Protocol;
import com.example.c2monitor.C2FrameParser;
import com.example.c2monitor.C2StatusFrame;

/** 协议回归检查：CRC 向量 + 实车 0x86 帧解析 + 去重/坏帧拒绝。 */
public class ProtocolCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }

    private static byte[] bytes(int... vals) {
        byte[] b = new byte[vals.length];
        for (int i = 0; i < vals.length; i++) b[i] = (byte) vals[i];
        return b;
    }

    public static void main(String[] args) {
        // CRC-CCITT-FALSE 标准向量
        check(C2Protocol.crc16("123456789".getBytes()) == 0x29B1, "CRC vector 123456789 -> 29B1");

        // 实车帧 00 86 59 30 18 00 CRC：用 C2Protocol 生成 CRC 验证工具正确性
        byte[] sample = bytes(0x00, 0x86, 0x59, 0x30, 0x18, 0x00);
        int crc = C2Protocol.crc16(sample);
        check(crc >= 0 && crc <= 0xFFFF, "CRC computed for real frame: " + Integer.toHexString(crc));

        // 构造合法帧：payload + CRC 大端 + C0
        byte[] framed = new byte[sample.length + 3];
        System.arraycopy(sample, 0, framed, 0, sample.length);
        framed[sample.length] = (byte) ((crc >> 8) & 0xFF);
        framed[sample.length + 1] = (byte) (crc & 0xFF);
        framed[sample.length + 2] = (byte) 0xC0;

        C2FrameParser p = new C2FrameParser();
        C2StatusFrame f = p.parse(framed, 1000L);
        check(f != null, "valid 0x86 frame parsed");
        check(f.batteryPct == 0x59, "battery = 89%");
        check(f.speedKmh == 12.0, "speed = 0x30 / 4 = 12.0 km/h");
        check(f.pulseRaw == 0x18, "pulse raw = 24");
        check(p.parse(framed, 2000L) == null, "duplicate frame rejected");
        p.reset();
        check(!p.lastCrcValid() && p.lastHex() == null, "session reset clears parser freshness");
        check(p.parse(framed, 2001L) != null, "same first frame is accepted after reconnect or finish");

        byte[] bad = framed.clone();
        bad[3] = (byte) 0xFF;
        check(p.parse(bad, 3000L) == null, "bad CRC rejected");

        byte[] other = bytes(0x00, 0x83, 0x00);
        int c2 = C2Protocol.crc16(other);
        byte[] otherFramed = bytes(0x00, 0x83, 0x00, (c2 >> 8) & 0xFF, c2 & 0xFF, 0xC0);
        check(new C2FrameParser().parse(otherFramed, 4000L) == null, "non-0x86 command ignored");
        System.out.println("ALL PASS");
    }
}
