package org.vcell.restq.limits;

import java.util.Locale;

/**
 * What the anonymous limiter does ({@value AnonymousLimitSettings#MODE}; docs/api-v2-anonymous-limits-design.md §4.1,
 * D20-12).
 */
public enum LimitMode {
    /** Charge anonymous requests and refuse those over their share ({@code 429}) or over the pod's capacity ({@code 503}). */
    ENFORCE,
    /**
     * Charge and count exactly as {@link #ENFORCE} would, and log the would-be refusals, but refuse nothing: for tuning the
     * numbers on dev. A would-be refusal takes no tokens and no concurrency slot, as a refusal would not.
     */
    OBSERVE,
    /** Do nothing: no classification, no charge, no count, no address on the request log line. */
    OFF;

    /** The setting's value: {@code enforce}, {@code observe} or {@code off}. */
    public String value() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** @throws IllegalArgumentException for anything but {@code enforce}, {@code observe} or {@code off} (any case) */
    public static LimitMode parse(String value) {
        if (value != null) {
            for (LimitMode m : values()) {
                if (m.value().equals(value.trim().toLowerCase(Locale.ROOT))) {
                    return m;
                }
            }
        }
        throw new IllegalArgumentException(AnonymousLimitSettings.MODE + " must be enforce, observe or off, not '" + value + "'");
    }
}
