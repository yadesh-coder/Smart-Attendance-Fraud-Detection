package com.smartattendance.cloud.common;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

public final class TimeUtils {

    private TimeUtils() {}

    public static Instant nowUtc() {
        return Instant.now();
    }

    public static Timestamp nowUtcTimestamp() {
        return Timestamp.from(Instant.now());
    }

    public static String toIsoUtc(Object value) {
        if (value == null) return "";
        if (value instanceof Timestamp ts) {
            return ts.toInstant().atOffset(ZoneOffset.UTC).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
        }
        if (value instanceof Instant inst) {
            return inst.atOffset(ZoneOffset.UTC).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
        }
        return String.valueOf(value);
    }
}
