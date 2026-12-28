package ru.easty.androidx.safepp.vault;

import org.junit.Test;

import static org.junit.Assert.*;

public class AutoLockTest {
    private final AutoLock timer = new AutoLock();

    @Test public void immediateAndInvalidSettingsFailClosed() {
        for (int seconds : new int[]{0, -1, 9999}) {
            assertEquals(0, timer.start(800, seconds));
            assertTrue(timer.expired(800));
        }
    }

    @Test public void deadlineIncludesSleepAndExpiresAtBoundary() {
        int[] seconds = {0, 15, 30, 60, 120, 300, 600, 900};
        for (int i = 1; i < seconds.length; i++) {
            assertEquals(seconds[i], AutoLock.secondsAt(i));
            long start = 4_000_000_000L;
            long delay = timer.start(start, seconds[i]);
            assertEquals(seconds[i] * 1000L, delay);
            assertFalse(timer.expired(start + delay - 1));
            assertTrue(timer.expired(start + delay));
            assertTrue(timer.expired(start + 86_400_000));
        }
    }

    @Test public void returningCancelsPreviousDeadline() {
        timer.start(0, 30);
        timer.cancel();
        assertFalse(timer.expired(45_000));
        timer.start(50_000, 30);
        assertFalse(timer.expired(79_999));
        assertTrue(timer.expired(80_000));
    }
}
