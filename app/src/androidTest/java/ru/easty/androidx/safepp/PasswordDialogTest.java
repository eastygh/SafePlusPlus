package ru.easty.androidx.safepp;

import android.app.AlertDialog;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.SeekBar;
import androidx.test.core.app.ActivityScenario;
import org.junit.Test;
import static org.junit.Assert.*;

public class PasswordDialogTest {
    @Test public void cancelKeepsValueAndInsertUsesSelectedOptions() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            java.util.concurrent.atomic.AtomicReference<EditText> field = new java.util.concurrent.atomic.AtomicReference<>();
            scenario.onActivity(activity -> {
                EditText value = new EditText(activity);
                field.set(value);
                value.setText("unchanged");
                AlertDialog first = new PasswordDialog(activity, true,
                        chars -> value.setText(chars, 0, chars.length)).show();
                first.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
                assertEquals("unchanged", value.getText().toString());
                AlertDialog second = new PasswordDialog(activity, true,
                        chars -> value.setText(chars, 0, chars.length)).show();
                for (int id : new int[]{R.id.lowercase, R.id.uppercase, R.id.symbols, R.id.digits}) {
                    ((CheckBox) second.findViewById(id)).setChecked(false);
                }
                assertFalse(second.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled());
                ((CheckBox) second.findViewById(R.id.digits)).setChecked(true);
                ((SeekBar) second.findViewById(R.id.length_slider)).setProgress(12);
                second.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            });
            scenario.onActivity(activity -> {
                EditText value = field.get();
                assertFalse("unchanged".contentEquals(value.getText()));
                assertTrue(value.getText().toString().matches("[0-9]{12}"));
            });
        }
    }
}
