package ru.easty.androidx.safepp.vault;

import org.junit.Test;
import static org.junit.Assert.*;

public class ClipboardExpiryTest {
    private int clears;
    private long run(long age, String marker) {
        return ClipboardExpiry.check("mine", age, ClipboardExpiry.index(30), () -> marker, () -> clears++);
    }

    @Test public void onlyOwnClipAtExpiry() {
        assertEquals(1, run(29999, "mine"));
        assertEquals(0, run(30000, "new copy"));
        assertEquals(0, run(30000, ""));
        assertEquals(0, clears);
        assertEquals(0, run(30000, "mine"));
        assertEquals(1, clears);
    }

    @Test public void waitForFocusThenCheckOwnershipAgain() {
        assertEquals(-1, run(40000, null));
        assertEquals(-1, ClipboardExpiry.check("mine", 40000, 2,
                () -> { throw new SecurityException(); }, () -> clears++));
        assertEquals(0, run(50000, "another app"));
        assertEquals(0, clears);
    }

    @Test public void allDurationsAndDisabled() {
        int i = 0;
        for (int seconds : new int[]{0, 15, 30, 60, 120, 300}) {
            assertEquals(seconds, ClipboardExpiry.seconds(i));
            assertEquals(seconds * 1000L, ClipboardExpiry.check("mine", 0, i++,
                    () -> { throw new AssertionError(); }, () -> clears++));
        }
        assertEquals(0, clears);
    }
}
