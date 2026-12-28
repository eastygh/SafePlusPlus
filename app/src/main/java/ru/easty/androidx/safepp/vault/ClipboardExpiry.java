package ru.easty.androidx.safepp.vault;

import java.util.function.Supplier;

/** A null description means Android did not grant access or the clipboard is empty. */
public final class ClipboardExpiry {
    private static final int[] SECONDS = {0, 15, 30, 60, 120, 300};
    public static final long RETRY_ON_FOCUS = -1;

    private ClipboardExpiry() {}

    public static int seconds(int index) {
        return SECONDS[index];
    }

    public static int index(int seconds) {
        for (int i = 0; i < SECONDS.length; i++) {
            if (SECONDS[i] == seconds) return i;
        }
        return 2;
    }

    /** Returns milliseconds to wait, zero when tracking ends, or RETRY_ON_FOCUS. */
    public static long check(String token, long age, int index, Supplier<String> read, Runnable clear) {
        if (index == 0 || token == null) return 0;
        long remaining = seconds(index) * 1000L - age;
        if (remaining > 0) return remaining;
        try {
            String current = read.get();
            if (current == null) return RETRY_ON_FOCUS;
            if (token.equals(current)) clear.run();
            return 0;
        } catch (SecurityException unavailable) {
            return RETRY_ON_FOCUS;
        }
    }
}
