package ru.easty.androidx.safepp;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.provider.MediaStore;
import android.text.format.Formatter;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import ru.easty.androidx.safepp.database.Attachment;

final class AttachmentPanel extends LinearLayout {
    private final Activity activity;
    private final SafeApplication app;
    private AlertDialog dialog;

    AttachmentPanel(Activity activity, SafeApplication app) {
        super(activity);
        this.activity = activity;
        this.app = app;
        setOrientation(VERTICAL);
        refresh();
    }

    private Button button(int text, Runnable action) {
        Button button = new Button(activity, null, 0, R.style.VaultAction);
        button.setText(text);
        button.setAllCaps(false);
        button.setEnabled(!app.fileBusy);
        button.setAlpha(app.fileBusy ? .5f : 1f);
        button.setOnClickListener(v -> action.run());
        return button;
    }

    void refresh() {
        removeAllViews();
        TextView heading = new TextView(activity);
        heading.setText(R.string.attachments);
        heading.setTextSize(20);
        heading.setTypeface(null, Typeface.BOLD);
        heading.setAccessibilityHeading(true);
        addView(heading);
        LinearLayout actions = new LinearLayout(activity);
        actions.addView(button(R.string.attach_photo, () -> pick(true)),
                new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        actions.addView(button(R.string.attach_file, () -> pick(false)),
                new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        addView(actions);
        if (app.fileMessage != R.string.blank) {
            TextView status = new TextView(activity);
            status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            status.setText(app.fileMessage);
            addView(status);
        }
        for (Attachment file : app.attachments) {
            boolean image = file.mime.startsWith("image/");
            Button row = button(R.string.attachments, () -> options(file, image));
            row.setText(activity.getString(R.string.file_details, file.name,
                    Formatter.formatFileSize(activity, file.size)));
            row.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            row.setTextColor(activity.getColor(R.color.ink));
            row.setCompoundDrawablesRelativeWithIntrinsicBounds(
                    image ? R.drawable.ic_photo : R.drawable.ic_file, 0, R.drawable.ic_more, 0);
            row.setCompoundDrawablePadding((int) (12 * getResources().getDisplayMetrics().density));
            addView(row);
        }
    }

    private void pick(boolean photo) {
        Intent intent = photo ? new Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*")
                : new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        launch(intent, null);
    }

    private void launch(Intent intent, String exportId) {
        app.startPicker(exportId);
        try {
            activity.startActivityForResult(intent, exportId == null ? AttachmentIO.PICK : AttachmentIO.SAVE);
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            app.cancelPicker();
            app.fileMessage = R.string.file_error;
            refresh();
        }
    }

    private void options(Attachment item, boolean image) {
        String save = activity.getString(R.string.export_file);
        String remove = activity.getString(R.string.remove_attachment);
        String[] options = image ? new String[]{activity.getString(R.string.preview_photo), save, remove}
                : new String[]{save, remove};
        show(new AlertDialog.Builder(activity).setTitle(item.name).setAdapter(new android.widget.ArrayAdapter<>(activity, R.layout.action_row, options), (d, index) -> {
            if (image && index == 0) {
                if (item.size > AttachmentIO.PREVIEW_LIMIT) {
                    app.fileMessage = R.string.preview_limit;
                    refresh();
                } else app.preview(item, this::showPhoto);
            } else if (index == options.length - 1) {
                show(new AlertDialog.Builder(activity).setMessage(
                        activity.getString(R.string.confirm_remove_file, item.name))
                        .setNegativeButton(R.string.cancel, null)
                        .setPositiveButton(R.string.remove_attachment, (confirm, which) -> app.removeFile(item)));
            } else {
                show(new AlertDialog.Builder(activity).setMessage(R.string.export_warning)
                        .setNegativeButton(R.string.cancel, null)
                        .setPositiveButton(R.string.export_file, (confirm, which) ->
                                launch(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                                        .addCategory(Intent.CATEGORY_OPENABLE).setType(item.mime)
                                        .putExtra(Intent.EXTRA_TITLE, item.name), item.id)));
            }
        }));
    }

    private void show(AlertDialog.Builder builder) {
        dialog = builder.create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
    }

    private void showPhoto(Bitmap bitmap) {
        if (!isAttachedToWindow() || !isShown()) {
            bitmap.recycle();
            return;
        }
        ImageView photo = new ImageView(activity);
        photo.setContentDescription(activity.getString(R.string.preview_photo));
        photo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        photo.setImageBitmap(bitmap);
        show(new AlertDialog.Builder(activity).setView(photo).setPositiveButton(R.string.close_card, null));
        dialog.getWindow().setLayout(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT);
        dialog.setOnDismissListener(d -> {
            photo.setImageDrawable(null);
            dialog = null;
        });
    }

    void dispose() {
        if (dialog != null) dialog.dismiss();
        dialog = null;
    }
}
