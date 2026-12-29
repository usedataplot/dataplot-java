package io.github.usedataplot.server;

import java.lang.reflect.Array;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.URI;
import java.net.URL;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.Temporal;
import java.util.Date;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Writes the few kinds of values an event may hold. Anything else is left out. */
final class Json {
    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT)
                    .withZone(ZoneOffset.UTC);

    private final StringBuilder out = new StringBuilder(256);
    private final Set<String> blocked;

    private Json(Set<String> blocked) {
        this.blocked = blocked;
    }

    /** An object, without the blocked names (in lower case) at any depth. */
    static String object(Map<?, ?> fields, Set<String> blocked) {
        Json json = new Json(blocked);
        json.writeMap(fields, 1);
        return json.out.toString();
    }

    static String time(Instant time) {
        return TIME.format(time);
    }

    /** What it is written as: a string, a number, a boolean, null, a map, a list or an array. */
    private static Object plain(Object value) {
        if (value instanceof Optional) return plain(((Optional<?>) value).orElse(null));
        if (value instanceof Enum) return ((Enum<?>) value).name();
        if (value instanceof Date) return time(Instant.ofEpochMilli(((Date) value).getTime()));
        if (value instanceof Instant) return time((Instant) value);
        if (value instanceof ZonedDateTime) return time(((ZonedDateTime) value).toInstant());
        if (value instanceof OffsetDateTime) return time(((OffsetDateTime) value).toInstant());
        boolean isText =
                value instanceof CharSequence
                        || value instanceof Character
                        || value instanceof Temporal
                        || value instanceof UUID
                        || value instanceof URI
                        || value instanceof URL;
        return isText ? value.toString() : value;
    }

    private static boolean canWrite(Object plain) {
        return plain == null
                || plain instanceof String
                || plain instanceof Boolean
                || plain instanceof Number
                || plain instanceof Map
                || plain instanceof Iterable
                || plain.getClass().isArray();
    }

    private void write(Object plain, int depth) {
        if (plain == null || plain instanceof Boolean) out.append(plain);
        else if (plain instanceof String) writeString((String) plain);
        else if (plain instanceof Number) writeNumber((Number) plain);
        else if (plain instanceof Map) writeMap((Map<?, ?>) plain, depth);
        else writeList(plain, depth);
    }

    private void writeNumber(Number number) {
        boolean isWhole =
                number instanceof Integer
                        || number instanceof Long
                        || number instanceof Short
                        || number instanceof Byte
                        || number instanceof BigInteger;
        if (isWhole || number instanceof BigDecimal) {
            out.append(number);
            return;
        }
        double value = number.doubleValue();
        if (!Double.isFinite(value)) out.append("null");
        // A float is written as it reads, not as the double closest to it.
        else out.append(number instanceof Float ? number.toString() : Double.toString(value));
    }

    private void writeMap(Map<?, ?> map, int depth) {
        checkDepth(depth);
        out.append('{');
        boolean isFirst = true;
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            String name = String.valueOf(entry.getKey());
            Object value = plain(entry.getValue());
            if (!canWrite(value) || blocked.contains(name.toLowerCase(Locale.ROOT))) continue;
            if (!isFirst) out.append(',');
            isFirst = false;
            writeString(name);
            out.append(':');
            write(value, depth + 1);
        }
        out.append('}');
    }

    private void writeList(Object list, int depth) {
        checkDepth(depth);
        out.append('[');
        int start = out.length();
        if (list instanceof Iterable) {
            for (Object item : (Iterable<?>) list) writeItem(item, start, depth);
        } else {
            int length = Array.getLength(list);
            for (int index = 0; index < length; index++) {
                writeItem(Array.get(list, index), start, depth);
            }
        }
        out.append(']');
    }

    private void writeItem(Object item, int start, int depth) {
        Object value = plain(item);
        if (!canWrite(value)) return;
        if (out.length() > start) out.append(',');
        write(value, depth + 1);
    }

    /** Also what stops a map that contains itself. */
    private void checkDepth(int depth) {
        if (depth > Rules.DEPTH) {
            throw new Rules.CannotSend("its properties are nested more than " + Rules.DEPTH + " deep");
        }
    }

    private void writeString(String text) {
        out.append('"');
        for (int index = 0; index < text.length(); index++) {
            char c = text.charAt(index);
            if (c == '"' || c == '\\') out.append('\\').append(c);
            else if (c < ' ') out.append(String.format("\\u%04x", (int) c));
            else out.append(c);
        }
        out.append('"');
    }
}
