package ru.easty.androidx.safepp;

import java.util.LinkedHashSet;
import java.util.Set;

/** Main thread only. Activity start/stop callbacks can overlap. */
final class ActiveScreens {
    private final Set<Runnable> screens = new LinkedHashSet<>();

    void start(Runnable render) {
        screens.add(render);
        render.run();
    }

    void stop(Runnable render) {
        screens.remove(render);
    }

    boolean isEmpty() {
        return screens.isEmpty();
    }

    void refresh() {
        for (Runnable render : screens.toArray(new Runnable[0])) {
            if (screens.contains(render)) render.run();
        }
    }
}
