// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.schedule;

import org.springframework.lang.Nullable;
import org.springframework.scheduling.support.CronExpression;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Optional;

/**
 * Cron parsing and slot resolution for scheduled {@link com.digitilius.editoriallab.entity.OfficeProcess}
 * rows.
 *
 * <p>Cron expressions may use five fields ({@code minute hour day-of-month month day-of-week}) or six
 * ({@code second minute hour day-of-month month day-of-week}). Five-field expressions are normalized by
 * prefixing {@code 0 } so they match Spring's {@link CronExpression} (seconds-first). Leading and
 * trailing whitespace is trimmed; internal fields are split on whitespace.
 *
 * <p>Office time zone: non-blank {@code timeZone} on the process row, otherwise {@link ZoneId#UTC}.
 */
public final class CronScheduleSupport {

    private static final java.time.Duration LOOKBACK = java.time.Duration.ofDays(400);

    private CronScheduleSupport() {
    }

    public static String normalizeCronExpression(String raw) {
        String trimmed = raw.trim();
        String[] fields = trimmed.split("\\s+");
        if (fields.length == 5) {
            return "0 " + trimmed;
        }
        if (fields.length == 6) {
            return trimmed;
        }
        throw new InvalidCronException("expected 5 or 6 cron fields, got " + fields.length);
    }

    public static CronExpression parseCron(String raw) {
        try {
            return CronExpression.parse(normalizeCronExpression(raw));
        } catch (InvalidCronException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new InvalidCronException(e.getMessage() == null ? "invalid cron" : e.getMessage(), e);
        }
    }

    public static ZoneId resolveZone(@Nullable String timeZone) {
        if (timeZone == null || timeZone.isBlank()) {
            return ZoneId.of("UTC");
        }
        try {
            return ZoneId.of(timeZone.trim());
        } catch (RuntimeException e) {
            throw new InvalidTimeZoneException(timeZone.trim(), e);
        }
    }

    /**
     * Latest scheduled fire time at or before {@code now} in the given zone, or empty when none falls in
     * the look-back window.
     */
    public static Optional<Instant> latestSlotAtOrBefore(CronExpression expression, ZoneId zone, Instant now) {
        Instant lowBound = now.minus(LOOKBACK);
        long lo = lowBound.toEpochMilli();
        long hi = now.toEpochMilli();
        Instant latestSlot = null;

        while (lo <= hi) {
            long mid = lo + (hi - lo) / 2;
            ZonedDateTime probe = Instant.ofEpochMilli(mid).atZone(zone).minusSeconds(1);
            ZonedDateTime next = expression.next(probe);
            if (next == null) {
                hi = mid - 1;
                continue;
            }
            Instant fire = next.toInstant();
            if (!fire.isAfter(now)) {
                latestSlot = fire;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }

        if (latestSlot != null) {
            return Optional.of(latestSlot);
        }
        ZonedDateTime fallback = expression.next(lowBound.atZone(zone).minusSeconds(1));
        if (fallback == null || fallback.toInstant().isAfter(now)) {
            return Optional.empty();
        }
        return Optional.of(fallback.toInstant());
    }

    public static class InvalidCronException extends RuntimeException {
        public InvalidCronException(String message) {
            super(message);
        }

        public InvalidCronException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    public static class InvalidTimeZoneException extends RuntimeException {
        public InvalidTimeZoneException(String zoneId, Throwable cause) {
            super(zoneId, cause);
        }
    }
}