package org.vcell.admin.cli.sim.reclaim;

import java.util.Arrays;
import java.util.Collection;

/**
 * An immutable set of database keys, held as a sorted {@code long[]} so that a few million keys fit in memory.
 * Keys are compared by their decimal digits, exactly as they appear after {@code SimID_} in a file name.
 */
public final class LiveKeys {

    /** A key longer than this cannot be a {@code long}; it is never live. */
    private static final int MAX_KEY_DIGITS = 18;

    private final long[] sorted;

    private LiveKeys(long[] sorted) {
        this.sorted = sorted;
    }

    public static LiveKeys of(long... keys) {
        long[] copy = keys.clone();
        Arrays.sort(copy);
        return new LiveKeys(dedupe(copy));
    }

    public static LiveKeys of(Collection<Long> keys) {
        long[] copy = new long[keys.size()];
        int i = 0;
        for (Long key : keys) {
            copy[i++] = key;
        }
        Arrays.sort(copy);
        return new LiveKeys(dedupe(copy));
    }

    /** Accumulates keys in a primitive array, for the millions of rows a database snapshot returns. */
    public static final class Builder {
        private long[] keys = new long[1024];
        private int size = 0;

        public Builder add(long key) {
            if (size == keys.length) {
                keys = Arrays.copyOf(keys, keys.length * 2);
            }
            keys[size++] = key;
            return this;
        }

        public LiveKeys build() {
            long[] copy = Arrays.copyOf(keys, size);
            Arrays.sort(copy);
            return new LiveKeys(dedupe(copy));
        }
    }

    public static LiveKeys union(LiveKeys a, LiveKeys b) {
        boolean bInA = true;
        for (long key : b.sorted) {
            if (!a.contains(key)) {
                bInA = false;
                break;
            }
        }
        if (bInA) {
            // the usual case (a user's own keys are in the global snapshot): no copy of millions of keys
            return a;
        }
        long[] all = new long[a.sorted.length + b.sorted.length];
        System.arraycopy(a.sorted, 0, all, 0, a.sorted.length);
        System.arraycopy(b.sorted, 0, all, a.sorted.length, b.sorted.length);
        Arrays.sort(all);
        return new LiveKeys(dedupe(all));
    }

    private static long[] dedupe(long[] sortedKeys) {
        if (sortedKeys.length == 0) {
            return sortedKeys;
        }
        int n = 1;
        for (int i = 1; i < sortedKeys.length; i++) {
            if (sortedKeys[i] != sortedKeys[n - 1]) {
                sortedKeys[n++] = sortedKeys[i];
            }
        }
        return Arrays.copyOf(sortedKeys, n);
    }

    public int size() {
        return sorted.length;
    }

    public boolean isEmpty() {
        return sorted.length == 0;
    }

    public boolean contains(long key) {
        return Arrays.binarySearch(sorted, key) >= 0;
    }

    /**
     * Whether the decimal digit string names a live key. A string with a leading zero never does, because
     * {@code KeyValue.toString()} never writes one: {@code SimID_012345} is not key 12345's name.
     */
    public boolean containsDigits(String digits) {
        if (digits.isEmpty() || digits.length() > MAX_KEY_DIGITS || digits.charAt(0) == '0') {
            return false;
        }
        for (int i = 0; i < digits.length(); i++) {
            char c = digits.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return contains(Long.parseLong(digits));
    }

    /**
     * The longest live key that is a proper prefix of {@code digits} (leaving at least one digit after it),
     * or null. This is the old-style ambiguity guard: {@code SimID_123450003.sim} may belong to key 12345.
     */
    public String longestLiveProperPrefix(String digits) {
        for (int len = digits.length() - 1; len >= 1; len--) {
            String prefix = digits.substring(0, len);
            if (containsDigits(prefix)) {
                return prefix;
            }
        }
        return null;
    }
}
