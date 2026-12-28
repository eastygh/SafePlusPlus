package ru.easty.androidx.safepp;

import android.app.Activity;
import android.app.AlertDialog;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

final class ActionMenu {
    private final Activity activity;
    private final LinearLayout body;
    private final AlertDialog dialog;

    ActionMenu(Activity activity) {
        this.activity = activity;
        body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(18), 0, dp(18), dp(12));
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(body);
        dialog = new AlertDialog.Builder(activity).setTitle(R.string.menu).setView(scroll)
                .setNegativeButton(android.R.string.cancel, null).create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    void section(int title) {
        TextView heading = new TextView(activity);
        heading.setText(title);
        heading.setAccessibilityHeading(true);
        heading.setTextColor(activity.getColor(R.color.muted));
        heading.setTextSize(14);
        heading.setTypeface(null, android.graphics.Typeface.BOLD);
        heading.setPadding(dp(4), dp(16), 0, dp(2));
        body.addView(heading);
    }

    void add(int label, int icon, boolean enabled, Runnable action) {
        boolean danger = label == R.string.danger_zone;
        Button row = new Button(activity, null, android.R.attr.borderlessButtonStyle);
        row.setAllCaps(false);
        row.setSingleLine(false);
        row.setText(label);
        row.setTextSize(16);
        row.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        row.setMinHeight(dp(52));
        row.setBackgroundTintList(null);
        row.setBackgroundResource(danger ? R.drawable.warning_action : R.drawable.outlined);
        row.setTextColor(activity.getColor(danger ? R.color.error : R.color.ink));
        row.setPaddingRelative(dp(14), dp(10), dp(10), dp(10));
        row.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, danger ? 0 : R.drawable.ic_next, 0);
        row.setCompoundDrawablePadding(dp(12));
        row.setEnabled(enabled);
        row.setAlpha(enabled ? 1f : .52f);
        row.setOnClickListener(v -> {
            dialog.dismiss();
            action.run();
        });
        var params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(danger ? 24 : 6);
        body.addView(row, params);
    }

    AlertDialog show() {
        dialog.show();
        return dialog;
    }
}
