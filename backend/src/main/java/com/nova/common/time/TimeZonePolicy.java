package com.nova.common.time;

import java.time.ZoneId;
import java.time.ZoneOffset;

/**
 * Nova's timezone policy.
 *
 * <p>A user timezone is an IANA zone identifier such as {@code Asia/Kolkata} or
 * {@code America/New_York}. Fixed offsets ({@code +05:30}) and unknown identifiers
 * are rejected; only an <em>absent</em> timezone (null or blank) falls back to UTC.
 * Invalid input is never silently accepted.</p>
 *
 * <p>This class is intentionally free of persistence and web concerns so the same
 * rules can be reused by schedules, notifications, and recurring transactions in
 * later Phase 8 sub-phases.</p>
 */
public final class TimeZonePolicy {

    private TimeZonePolicy() {
    }

    /**
     * Resolves a timezone identifier to a {@link ZoneId}.
     *
     * @throws IllegalArgumentException when the value is non-blank but is not a
     *                                  recognised IANA zone identifier
     */
    public static ZoneId resolve(String timezone) {
        if (timezone == null || timezone.isBlank()) {
            return ZoneOffset.UTC;
        }
        String id = timezone.trim();
        if (!ZoneId.getAvailableZoneIds().contains(id)) {
            throw new IllegalArgumentException(
                    "Timezone must be a valid IANA zone identifier (for example Asia/Kolkata).");
        }
        return ZoneId.of(id);
    }

    /**
     * Normalises a user-supplied timezone for storage while preserving the
     * "absent means UTC fallback later" rule: null and blank become {@code null}.
     *
     * @throws IllegalArgumentException when the value is invalid
     */
    public static String normalize(String timezone) {
        if (timezone == null || timezone.isBlank()) {
            return null;
        }
        return resolve(timezone).getId();
    }
}
