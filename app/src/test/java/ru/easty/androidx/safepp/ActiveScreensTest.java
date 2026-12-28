package ru.easty.androidx.safepp;

import org.junit.Test;
import static org.junit.Assert.*;

public class ActiveScreensTest {
    @Test public void stoppingOldScreenKeepsNewScreenReceivingFolderUpdates() {
        ActiveScreens screens = new ActiveScreens();
        int[] calls = new int[2];
        Runnable old = () -> calls[0]++;
        Runnable current = () -> calls[1]++;
        screens.start(old);
        screens.start(current);
        screens.stop(old);
        assertFalse(screens.isEmpty());
        screens.refresh();
        assertArrayEquals(new int[]{1, 2}, calls);
        screens.stop(current);
        assertTrue(screens.isEmpty());
        screens.refresh();
        assertArrayEquals(new int[]{1, 2}, calls);
        screens.start(old);
        assertArrayEquals(new int[]{2, 2}, calls);
    }
}
