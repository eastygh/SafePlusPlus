package ru.easty.androidx.safepp.vault;

/** Main-thread timer. All times use elapsedRealtime, including time spent asleep. */
public final class AutoLock {
    private static final int[] SECONDS = {0, 15, 30, 60, 120, 300, 600, 900};
    private long deadline = -1;

    public static int indexOf(int seconds) {
        for (int i = 0; i < SECONDS.length; i++) {
            if (SECONDS[i] == seconds) return i;
        }
        return 0;
    }

    public static int secondsAt(int index) {
        return SECONDS[index];
    }

    public long start(long now, int seconds) {
        long delay = SECONDS[indexOf(seconds)] * 1000L;
        deadline = now + delay;
        return delay;
    }

    public boolean expired(long now) {
        return deadline >= 0 && now >= deadline;
    }

    public void cancel() {
        deadline = -1;
    }
}
