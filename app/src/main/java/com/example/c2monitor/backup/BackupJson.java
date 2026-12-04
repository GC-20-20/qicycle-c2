package com.example.c2monitor.backup;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 小型严格 JSON 读写，保持纯 Java 可测试，不依赖 org.json。 */
public final class BackupJson {
    private BackupJson() {}

    public static Map<String, Object> readObject(byte[] bytes) throws IOException {
        Object value = new Parser(new String(bytes, StandardCharsets.UTF_8)).parse();
        if (!(value instanceof Map)) throw new IOException("expected JSON object");
        return castObject(value);
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> castObject(Object value) throws IOException {
        if (!(value instanceof Map)) throw new IOException("expected object");
        return (Map<String, Object>) value;
    }

    public static Map<String, Object> requireObject(Object value, String name) throws IOException {
        return castObject(value);
    }

    public static int requireInt(Map<String, Object> object, String name) throws IOException {
        return (int) requireLong(object.get(name), name);
    }

    public static long requireLong(Object value, String name) throws IOException {
        if (!(value instanceof Number) || !(value instanceof Long || value instanceof Integer))
            throw new IOException("expected integer: " + name);
        return ((Number) value).longValue();
    }

    public static String requireString(Object value, String name) throws IOException {
        if (!(value instanceof String)) throw new IOException("expected string: " + name);
        return (String) value;
    }

    public static String write(Object value) {
        StringBuilder out = new StringBuilder();
        writeValue(out, value);
        return out.toString();
    }

    private static void writeValue(StringBuilder out, Object value) {
        if (value == null) out.append("null");
        else if (value instanceof String) writeString(out, (String) value);
        else if (value instanceof Boolean || value instanceof Number) out.append(value);
        else if (value instanceof Map) {
            out.append('{'); boolean first = true;
            for (Map.Entry<?, ?> e : ((Map<?, ?>) value).entrySet()) {
                if (!first) out.append(','); first = false;
                writeString(out, String.valueOf(e.getKey())); out.append(':'); writeValue(out, e.getValue());
            }
            out.append('}');
        } else if (value instanceof List) {
            out.append('['); boolean first = true;
            for (Object item : (List<?>) value) {
                if (!first) out.append(','); first = false; writeValue(out, item);
            }
            out.append(']');
        } else throw new IllegalArgumentException("unsupported JSON value");
    }

    private static void writeString(StringBuilder out, String value) {
        out.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '"' || c == '\\') out.append('\\').append(c);
            else if (c < 0x20) out.append(String.format("\\u%04x", (int) c));
            else out.append(c);
        }
        out.append('"');
    }

    private static final class Parser {
        private final String text;
        private int pos;
        Parser(String text) { this.text = text; }
        private static final int MAX_DEPTH = 64;
        Object parse() throws IOException {
            Object value = value(0); whitespace();
            if (pos != text.length()) throw new IOException("trailing JSON content");
            return value;
        }
        private Object value(int depth) throws IOException {
            whitespace();
            if (pos >= text.length()) throw new IOException("unexpected end");
            char c = text.charAt(pos);
            if ((c == '{' || c == '[') && depth >= MAX_DEPTH)
                throw new IOException("JSON nesting depth exceeds limit");
            if (c == '{') return object(depth + 1);
            if (c == '[') return array(depth + 1);
            if (c == '"') return string();
            if (text.startsWith("true", pos)) { pos += 4; return Boolean.TRUE; }
            if (text.startsWith("false", pos)) { pos += 5; return Boolean.FALSE; }
            if (text.startsWith("null", pos)) { pos += 4; return null; }
            return number();
        }
        private Map<String, Object> object(int depth) throws IOException {
            pos++; whitespace(); Map<String, Object> out = new LinkedHashMap<>();
            if (take('}')) return out;
            do {
                whitespace(); String key = string(); whitespace();
                if (!take(':')) throw new IOException("expected colon");
                if (out.put(key, value(depth)) != null) throw new IOException("duplicate JSON key");
                whitespace();
                if (take('}')) return out;
                if (!take(',')) throw new IOException("expected comma");
            } while (true);
        }
        private List<Object> array(int depth) throws IOException {
            pos++; whitespace(); List<Object> out = new ArrayList<>();
            if (take(']')) return out;
            do {
                out.add(value(depth)); whitespace();
                if (take(']')) return out;
                if (!take(',')) throw new IOException("expected comma");
            } while (true);
        }
        private String string() throws IOException {
            if (!take('"')) throw new IOException("expected string");
            StringBuilder out = new StringBuilder();
            while (pos < text.length()) {
                char c = text.charAt(pos++);
                if (c == '"') return out.toString();
                if (c == '\\') {
                    if (pos >= text.length()) throw new IOException("bad escape");
                    char e = text.charAt(pos++);
                    if (e == '"' || e == '\\' || e == '/') out.append(e);
                    else if (e == 'b') out.append('\b'); else if (e == 'f') out.append('\f');
                    else if (e == 'n') out.append('\n'); else if (e == 'r') out.append('\r');
                    else if (e == 't') out.append('\t');
                    else if (e == 'u') {
                        if (pos + 4 > text.length()) throw new IOException("bad unicode");
                        try { out.append((char) Integer.parseInt(text.substring(pos, pos + 4), 16)); }
                        catch (NumberFormatException ex) { throw new IOException("bad unicode"); }
                        pos += 4;
                    } else throw new IOException("bad escape");
                } else {
                    if (c < 0x20) throw new IOException("control character in string");
                    out.append(c);
                }
            }
            throw new IOException("unterminated string");
        }
        private Number number() throws IOException {
            int start = pos;
            if (take('-')) {}
            if (take('0')) {}
            else { if (pos >= text.length() || text.charAt(pos) < '1' || text.charAt(pos) > '9') throw new IOException("bad number"); while (pos < text.length() && Character.isDigit(text.charAt(pos))) pos++; }
            boolean integer = true;
            if (take('.')) { integer = false; digits(); }
            if (pos < text.length() && (text.charAt(pos) == 'e' || text.charAt(pos) == 'E')) {
                integer = false; pos++; if (pos < text.length() && (text.charAt(pos) == '+' || text.charAt(pos) == '-')) pos++; digits();
            }
            String token = text.substring(start, pos);
            try {
                if (integer) return Long.valueOf(token);
                double value = Double.parseDouble(token);
                // 显式判 NaN/Infinity：Java 8 的 isFinite 是 API 24 才有的方法，
                // minSdk 23 上会在恢复备份解析数字时抛 NoSuchMethodError。
                if (Double.isNaN(value) || Double.isInfinite(value)) throw new IOException("non-finite number");
                return value;
            } catch (NumberFormatException e) { throw new IOException("bad number"); }
        }
        private void digits() throws IOException {
            int start = pos;
            while (pos < text.length() && Character.isDigit(text.charAt(pos))) pos++;
            if (start == pos) throw new IOException("expected digit");
        }
        private boolean take(char c) { if (pos < text.length() && text.charAt(pos) == c) { pos++; return true; } return false; }
        private void whitespace() { while (pos < text.length() && " \r\n\t".indexOf(text.charAt(pos)) >= 0) pos++; }
    }
}
