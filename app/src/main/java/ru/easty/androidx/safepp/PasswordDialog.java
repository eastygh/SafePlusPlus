package ru.easty.androidx.safepp;

import android.app.Activity;
import android.app.AlertDialog;
import android.view.View;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.ImageButton;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.function.Consumer;

import ru.easty.androidx.safepp.crypto.PasswordGenerator;
import ru.easty.androidx.safepp.crypto.PasswordGenerator.Group;

/** The receiver must copy the characters before returning. */
final class PasswordDialog {
    private final Activity activity;
    private final AlertDialog dialog;
    private final View form;
    private final SeekBar slider;
    private final ImageButton eye;
    private final TextView preview;
    private final EnumSet<Group> groups = EnumSet.allOf(Group.class);
    private char[] candidate = new char[0];

    PasswordDialog(Activity activity, boolean replacing, Consumer<char[]> insert) {
        this.activity = activity;
        form = activity.getLayoutInflater().inflate(R.layout.password_generator, null);
        slider = form.findViewById(R.id.length_slider);
        slider.setMax(PasswordGenerator.MAX);
        slider.setMin(PasswordGenerator.MIN);
        slider.setProgress(PasswordGenerator.DEFAULT_LENGTH);
        preview = form.findViewById(R.id.generated_preview);
        eye = form.findViewById(R.id.generated_eye);
        eye.setOnClickListener(v -> showPreview(!v.isSelected()));
        dialog = new AlertDialog.Builder(activity)
                .setTitle(R.string.generator)
                .setView(form)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(replacing ? R.string.replace_value : R.string.use_password,
                        (d, which) -> {
                            if (candidate.length > 0) insert.accept(candidate);
                        }).create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.setOnDismissListener(d -> {
            Arrays.fill(candidate, (char) 0);
            preview.setText(null);
        });
        bind(R.id.lowercase, Group.LOWER);
        bind(R.id.uppercase, Group.UPPER);
        bind(R.id.digits, Group.DIGITS);
        bind(R.id.symbols, Group.SYMBOLS);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean user) {
                regenerate();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        form.findViewById(R.id.regenerate).setOnClickListener(v -> regenerate());
    }

    AlertDialog show() {
        dialog.show();
        regenerate();
        return dialog;
    }

    private void bind(int id, Group group) {
        CheckBox option = form.findViewById(id);
        option.setOnCheckedChangeListener((button, checked) -> {
            if (checked) groups.add(group);
            else groups.remove(group);
            regenerate();
        });
    }

    private void regenerate() {
        Arrays.fill(candidate, (char) 0);
        int length = slider.getProgress();
        TextView label = form.findViewById(R.id.length_label);
        label.setText(activity.getString(R.string.password_length, length));
        boolean valid = !groups.isEmpty();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(valid);
        form.findViewById(R.id.regenerate).setEnabled(valid);
        eye.setEnabled(valid);
        TextView hint = form.findViewById(R.id.generator_hint);
        hint.setText(valid ? R.string.generator_hint : R.string.choose_groups);
        hint.setTextColor(activity.getColor(valid ? R.color.muted : R.color.error));
        candidate = valid ? PasswordGenerator.generate(length, groups) : new char[0];
        showPreview(valid && eye.isSelected());
    }

    private void showPreview(boolean reveal) {
        eye.setSelected(reveal);
        eye.setImageResource(reveal ? R.drawable.ic_eye : R.drawable.ic_eye_off);
        eye.setContentDescription(activity.getString(reveal ? R.string.conceal : R.string.reveal));
        if (reveal) preview.setText(candidate, 0, candidate.length);
        else preview.setText(candidate.length == 0 ? "" : "••••••••");
    }
}
