package ru.easty.androidx.safepp;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.widget.EditText;
import android.view.WindowManager;
import androidx.test.core.app.ApplicationProvider;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import androidx.test.core.app.ActivityScenario;
import org.junit.Test;
import static org.junit.Assert.assertTrue;

public class MainActivityTest {
    @Test
    public void protectsWindowFromScreenshots() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> assertTrue(
                    (activity.getWindow().getAttributes().flags
                            & WindowManager.LayoutParams.FLAG_SECURE) != 0));
        }
    }

    @Test
    public void themesSurviveRecreationWithoutRestoringPassword() {
        Context app = ApplicationProvider.getApplicationContext();
        SharedPreferences prefs = app.getSharedPreferences("appearance", Context.MODE_PRIVATE);
        int original = prefs.getInt("mode", 0);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            int[] modes = {Configuration.UI_MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_YES,
                    app.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK};
            for (int i = 0; i < modes.length; i++) {
                int expected = modes[i];
                scenario.onActivity(activity -> {
                    for (int id : new int[]{R.id.password, R.id.repeat}) {
                        EditText input = activity.findViewById(id);
                        assertFalse(input.isSaveEnabled());
                        input.setText("test-only");
                    }
                });
                prefs.edit().putInt("mode", (i + 1) % 3).apply();
                scenario.recreate();
                scenario.onActivity(activity -> {
                    assertEquals(expected, activity.getResources().getConfiguration().uiMode
                            & Configuration.UI_MODE_NIGHT_MASK);
                    for (int id : new int[]{R.id.password, R.id.repeat}) {
                        EditText input = activity.findViewById(id);
                        assertEquals(0, input.length());
                    }
                });
            }
        } finally {
            prefs.edit().putInt("mode", original).apply();
        }
    }
}
