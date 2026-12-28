package ru.easty.androidx.safepp;

import android.app.Activity;
import android.app.AlertDialog;
import android.view.View;
import android.view.WindowManager;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.BaseAdapter;
import java.util.function.Consumer;
import ru.easty.androidx.safepp.database.CardIcon;

final class IconPicker {
    private final Activity activity;

    IconPicker(Activity activity) {
        this.activity = activity;
    }

    private int dp(int size) {
        return Math.round(size * activity.getResources().getDisplayMetrics().density);
    }

    AlertDialog show(CardIcon selected, int resetLabel, Consumer<String> choose) {
        CardIcon[] icons = CardIcon.values();
        GridView grid = new GridView(activity);
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setColumnWidth(dp(56));
        grid.setPadding(dp(12), dp(8), dp(12), dp(8));
        grid.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return icons.length; }
            @Override public CardIcon getItem(int i) { return icons[i]; }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View reuse, android.view.ViewGroup parent) {
                ImageView cell = reuse == null ? new ImageView(activity) : (ImageView) reuse;
                cell.setLayoutParams(new GridView.LayoutParams(GridView.LayoutParams.MATCH_PARENT, dp(56)));
                cell.setPadding(dp(8), dp(8), dp(8), dp(8));
                cell.setImageResource(CardIcons.resource(icons[i]));
                cell.setContentDescription(icons[i].key());
                cell.setActivated(icons[i] == selected);
                cell.setBackgroundColor(icons[i] == selected
                        ? (activity.getColor(R.color.accent) & 0x00ffffff) | 0x44000000 : 0);
                return cell;
            }
        });
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle(R.string.choose_icon)
                .setView(grid).setNegativeButton(R.string.cancel, null)
                .setNeutralButton(resetLabel, (d, which) -> choose.accept(null)).create();
        grid.setOnItemClickListener((parent, view, index, id) -> {
            choose.accept(icons[index].key());
            dialog.dismiss();
        });
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
        if (selected != null) grid.setSelection(selected.ordinal());
        return dialog;
    }

}
