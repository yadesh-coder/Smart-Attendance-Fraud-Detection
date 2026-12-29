package com.smartattendance.cloud.common;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Date;

public final class TimeUtils {

    private TimeUtils() {}

    public static Instant nowUtc() {
        return Instant.now();
    }

    public static Timestamp nowUtcTimestamp() {
        return Timestamp.from(Instant.now());
    }

    /**
     * Safely converts JDBC date/time objects into a UTC Instant.
     * MySQL Connector/J 8.x returns java.time.LocalDateTime (not java.sql.Timestamp)
     * for DATETIME/DATETIME(6) columns when serverTimezone=UTC is configured.
     */
    public static Instant toUtcInstant(Object value) {
        if (value == null) return null;
        if (value instanceof Timestamp ts) return ts.toInstant();
        if (value instanceof Instant inst) return inst;
        if (value instanceof LocalDateTime ldt) return ldt.toInstant(ZoneOffset.UTC);
        if (value instanceof OffsetDateTime odt) return odt.toInstant();
        if (value instanceof ZonedDateTime zdt) return zdt.toInstant();
        if (value instanceof Date d) return d.toInstant();
        return null;
    }

    public static String toIsoUtc(Object value) {
        if (value == null) return "";
        Instant inst = toUtcInstant(value);
        if (inst != null) {
            return inst.atOffset(ZoneOffset.UTC).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
        }
        return String.valueOf(value);
    }
}
