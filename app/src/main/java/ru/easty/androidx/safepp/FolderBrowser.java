package ru.easty.androidx.safepp;

import android.app.Activity;
import android.text.TextWatcher;
import android.text.Editable;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import java.util.List;
import android.app.AlertDialog;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ImageButton;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.view.Gravity;
import ru.easty.androidx.safepp.database.CardIcon;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import ru.easty.androidx.safepp.database.Folder;
import ru.easty.androidx.safepp.database.Card;

final class FolderBrowser extends BaseAdapter {
    private final Activity activity;
    private final SafeApplication app;
    private final ListView list;
    private final OnBackInvokedCallback back;
    private boolean registered;
    private final EditText search;
    private boolean syncing;
    private String shownQuery;
    private AlertDialog dialog, iconPicker;
    private PopupMenu popup;
    private Folder shown;
    private final CardSheet cardSheet;

    FolderBrowser(Activity activity, SafeApplication app) {
        this.activity = activity;
        this.app = app;
        cardSheet = new CardSheet(activity, app);
        activity.findViewById(R.id.add_card).setOnClickListener(v -> cardSheet.chooseTemplate());
        back = this::navigateUp;
        search = activity.findViewById(R.id.search_text);
        activity.findViewById(R.id.search_button).setOnClickListener(v -> {
            app.search("");
            search.requestFocus();
            search.post(() -> {
                if (search.hasFocus() && search.getWindowInsetsController() != null) {
                    search.getWindowInsetsController().show(WindowInsets.Type.ime());
                }
            });
        });
        search.setOnEditorActionListener((v, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH) return false;
            hideKeyboard();
            return true;
        });
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                if (!syncing && app.query != null) app.search(s.toString());
            }
        });
        list = activity.findViewById(R.id.folder_list);
        list.setAdapter(this);
        activity.findViewById(R.id.up).setOnClickListener(v -> navigateUp());
        activity.findViewById(R.id.add_folder).setOnClickListener(v -> edit(null));
        activity.findViewById(R.id.lock_vault).setOnClickListener(v -> app.lock());
    }

    private void hideKeyboard() {
        if (search.getWindowInsetsController() != null) {
            search.getWindowInsetsController().hide(WindowInsets.Type.ime());
        }
        search.clearFocus();
    }

    private void navigateUp() {
        if (app.query == null) app.up();
        else {
            hideKeyboard();
            app.search(null);
        }
    }

    private void syncSearch(String text) {
        syncing = true;
        search.setText(text);
        search.setSelection(search.length());
        syncing = false;
    }

    void render(boolean open) {
        activity.findViewById(R.id.browser).setVisibility(open ? View.VISIBLE : View.GONE);
        activity.findViewById(R.id.lock_vault).setVisibility(open ? View.VISIBLE : View.GONE);
        if (!open) {
            hide();
            return;
        }
        boolean returning = list.getAdapter() == null;
        if (returning) list.setAdapter(this);
        Folder current = app.current();
        boolean searching = app.query != null;
        activity.findViewById(R.id.search_button).setEnabled(!app.fileBusy);
        activity.findViewById(R.id.up).setEnabled(!app.fileBusy);
        if (registered != (searching || current != null)) {
            registered = searching || current != null;
            if (registered) activity.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, back);
            else activity.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(back);
        }
        TextView title = activity.findViewById(R.id.folder_title);
        title.setText(current == null ? app.vaultName() : current.name);
        title.setVisibility(searching ? View.GONE : View.VISIBLE);
        View description = activity.findViewById(R.id.folder_description);
        description.setVisibility(!searching && current != null && current.description != null
                ? View.VISIBLE : View.GONE);
        description.setOnClickListener(v -> {
            Folder folder = app.current();
            if (folder == null || folder.description == null) return;
            dialog = new AlertDialog.Builder(activity).setTitle(R.string.xml_description)
                    .setMessage(folder.description).setPositiveButton(android.R.string.ok, null).create();
            showSecure();
        });
        android.widget.ImageButton up = activity.findViewById(R.id.up);
        up.setVisibility(registered ? View.VISIBLE : View.GONE);
        up.setImageResource(searching ? R.drawable.ic_back : R.drawable.ic_up_level);
        up.setContentDescription(activity.getString(searching ? R.string.end_search : R.string.up));
        up.setTooltipText(up.getContentDescription());
        search.setVisibility(searching ? View.VISIBLE : View.GONE);
        if (!java.util.Objects.equals(shownQuery, app.query)) {
            shownQuery = app.query;
            if (!searching || !app.query.contentEquals(search.getText())) syncSearch(app.query);
            list.setSelection(0);
        }
        activity.findViewById(R.id.search_button).setVisibility(searching ? View.GONE : View.VISIBLE);
        activity.findViewById(R.id.create_actions).setVisibility(searching ? View.GONE : View.VISIBLE);
        TextView emptyText = activity.findViewById(R.id.no_folders);
        emptyText.setText(!searching ? R.string.no_folders
                : app.query.isBlank() ? R.string.search_hint : R.string.no_results);
        TextView status = activity.findViewById(R.id.folder_message);
        status.setText(app.fileBusy ? R.string.file_working : app.message);
        status.setVisibility(!app.fileBusy && app.message == R.string.blank ? View.GONE : View.VISIBLE);
        cardSheet.render();
        activity.findViewById(R.id.add_card).setEnabled(!app.loading && !app.fileBusy);
        activity.findViewById(R.id.add_folder).setEnabled(!app.loading && !app.fileBusy);
        activity.findViewById(R.id.folder_progress).setVisibility(app.loading ? View.VISIBLE : View.INVISIBLE);
        boolean empty = !app.loading && getCount() == 0 && app.message == R.string.blank;
        activity.findViewById(R.id.no_folders).setVisibility(empty ? View.VISIBLE : View.GONE);
        list.setVisibility(empty ? View.GONE : View.VISIBLE);
        notifyDataSetChanged();
        if (returning && getCount() > 0) {
            list.setSelectionFromTop(Math.min(app.firstRow, getCount() - 1), app.rowOffset);
            app.firstRow = app.rowOffset = 0;
        } else if (shown != current) list.setSelection(0);
        shown = current;
    }

    void hide() {
        cardSheet.hide();
        shownQuery = null;
        if (search.length() > 0) syncSearch("");
        if (app.state() == SafeApplication.State.OPEN && list.getChildCount() > 0) {
            app.firstRow = list.getFirstVisiblePosition();
            app.rowOffset = list.getChildAt(0).getTop() - list.getPaddingTop();
        }
        if (iconPicker != null) iconPicker.dismiss();
        iconPicker = null;
        if (dialog != null) dialog.dismiss();
        if (popup != null) popup.dismiss();
        dialog = null;
        popup = null;
        if (registered) activity.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(back);
        registered = false;
        shown = null;
        list.setAdapter(null);
        activity.findViewById(R.id.browser).setVisibility(View.GONE);
        ((TextView) activity.findViewById(R.id.folder_title)).setText(null);
    }

    @Override public int getCount() { return app.children.size() + app.cards.size(); }
    @Override public Object getItem(int position) {
        return position < app.children.size() ? app.children.get(position)
                : app.cards.get(position - app.children.size());
    }
    @Override public long getItemId(int position) { return position; }

    private String location(String parent) {
        List<Folder> path = app.results.path(parent);
        StringBuilder text = new StringBuilder(app.vaultName());
        for (int i = path.size() - 1; i >= 0; i--) text.append(" › ").append(path.get(i).name);
        return text.toString();
    }

    @Override public View getView(int position, View row, ViewGroup parent) {
        if (row == null) row = activity.getLayoutInflater().inflate(R.layout.folder_row, parent, false);
        TextView name = row.findViewById(R.id.folder_name);
        View actions = row.findViewById(R.id.actions);
        actions.setEnabled(!app.loading && !app.fileBusy);
        Object item = getItem(position);
        actions.setVisibility(app.results != null && item instanceof Folder ? View.GONE : View.VISIBLE);
        TextView location = row.findViewById(R.id.result_path);
        location.setVisibility(app.results == null ? View.GONE : View.VISIBLE);
        if (app.results != null) {
            location.setText(location(item instanceof Folder f ? f.parentId : ((Card) item).folderId));
        } else location.setText(null);
        if (item instanceof Folder folder) {
            name.setText(folder.name);
            name.setCompoundDrawablesRelative(folderIcon(folder.icon), null, null, null);
            name.setOnClickListener(v -> {
                if (app.query != null) hideKeyboard();
                app.enter(folder);
            });
            actions.setContentDescription(activity.getString(R.string.folder_options, folder.name));
            actions.setOnClickListener(v -> options(v, folder));
        } else {
            Card card = (Card) item;
            name.setText(card.title);
            CardIcons.show(name, card.template, card.icon);
            name.setOnClickListener(v -> {
                if (app.query != null) hideKeyboard();
                app.openCard(card, false);
            });
            actions.setContentDescription(activity.getString(R.string.card_actions, card.title));
            actions.setOnClickListener(v -> cardOptions(v, card));
        }
        location.setOnClickListener(v -> name.performClick());
        return row;
    }

    private void cardOptions(View anchor, Card card) {
        if (app.query != null) hideKeyboard();
        popup = new PopupMenu(activity, anchor);
        popup.setForceShowIcon(true);
        popup.getMenu().add(R.string.edit_card).setIcon(R.drawable.ic_pencil).setOnMenuItemClickListener(item -> {
            app.openCard(card, true);
            return true;
        });
        popup.getMenu().add(R.string.delete_card).setIcon(R.drawable.ic_remove_field).setOnMenuItemClickListener(item -> {
            dialog = new AlertDialog.Builder(activity)
                    .setMessage(activity.getString(R.string.confirm_card, card.title))
                    .setNegativeButton(R.string.cancel, null)
                    .setPositiveButton(R.string.delete_card,
                            (d, which) -> app.folders(session -> session.deleteCard(card.id)))
                    .create();
            showSecure();
            return true;
        });
        popup.show();
    }

    private void options(View anchor, Folder folder) {
        if (app.query != null) hideKeyboard();
        popup = new PopupMenu(activity, anchor);
        popup.setForceShowIcon(true);
        popup.getMenu().add(R.string.copy_name).setIcon(R.drawable.ic_copy).setOnMenuItemClickListener(item -> {
            if (app.state() != SafeApplication.State.OPEN) return true;
            app.clipboard.copy(folder.name);
            return true;
        });
        popup.getMenu().add(R.string.edit_folder).setIcon(R.drawable.ic_pencil).setOnMenuItemClickListener(item -> {
            edit(folder);
            return true;
        });
        popup.getMenu().add(R.string.delete_folder).setIcon(R.drawable.ic_remove_field).setOnMenuItemClickListener(item -> {
            dialog = new AlertDialog.Builder(activity)
                    .setMessage(activity.getString(R.string.confirm_delete, folder.name))
                    .setNegativeButton(R.string.cancel, null)
                    .setPositiveButton(R.string.delete_folder,
                            (d, which) -> app.folders(session -> session.deleteEmptyFolder(folder.id)))
                    .create();
            showSecure();
            return true;
        });
        popup.show();
    }

    private void showSecure() {
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
    }

    private int dp(int size) {
        return Math.round(size * activity.getResources().getDisplayMetrics().density);
    }

    private Drawable folderIcon(String key) {
        CardIcon choice = CardIcon.named(key);
        Drawable folder = activity.getDrawable(R.drawable.ic_folder);
        if (choice == null) {
            folder.setBounds(0, 0, dp(28), dp(28));
            return folder;
        }
        LayerDrawable layers = new LayerDrawable(new Drawable[]{
                activity.getDrawable(CardIcons.resource(choice)),
                activity.getDrawable(R.drawable.folder_badge), folder});
        layers.setLayerSize(0, dp(28), dp(28));
        layers.setLayerGravity(0, Gravity.TOP | Gravity.LEFT);
        layers.setLayerSize(1, dp(17), dp(17));
        layers.setLayerSize(2, dp(15), dp(15));
        layers.setLayerInset(2, 0, 0, dp(1), dp(1));
        for (int i = 1; i <= 2; i++) layers.setLayerGravity(i, Gravity.BOTTOM | Gravity.RIGHT);
        layers.setBounds(0, 0, dp(32), dp(32));
        return layers;
    }

    private void edit(Folder folder) {
        EditText input = new EditText(activity);
        input.setSingleLine();
        input.setHint(R.string.folder_name);
        input.setSaveEnabled(false);
        input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        if (folder != null) {
            input.setText(folder.name);
            input.selectAll();
        }
        LinearLayout container = new LinearLayout(activity);
        container.setGravity(Gravity.CENTER_VERTICAL);
        container.setPadding(dp(16), dp(8), dp(24), 0);
        ImageButton icon = new ImageButton(activity, null, android.R.attr.borderlessButtonStyle);
        icon.setPadding(dp(8), dp(8), dp(8), dp(8));
        icon.setContentDescription(activity.getString(R.string.choose_icon));
        icon.setTooltipText(activity.getString(R.string.choose_icon));
        icon.setTag(folder == null ? null : folder.icon);
        icon.setImageDrawable(folderIcon((String) icon.getTag()));
        icon.setOnClickListener(v -> iconPicker = new IconPicker(activity).show(
                CardIcon.named((String) icon.getTag()), R.string.default_folder_icon, key -> {
                    icon.setTag(key);
                    icon.setImageDrawable(folderIcon(key));
                }));
        container.addView(icon, dp(48), dp(48));
        container.addView(input, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        dialog = new AlertDialog.Builder(activity)
                .setTitle(folder == null ? R.string.new_folder : R.string.edit_folder)
                .setView(container)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.save, null).create();
        showSecure();
        input.requestFocus();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String name = input.getText().toString().strip();
            if (name.isEmpty()) {
                input.setError(activity.getString(R.string.folder_name));
                return;
            }
            String parent = app.current() == null ? null : app.current().id;
            String iconKey = (String) icon.getTag();
            dialog.dismiss();
            app.folders(session -> {
                if (folder == null) session.createFolder(parent, name, iconKey);
                else session.editFolder(folder.id, name, iconKey);
                return true;
            });
        });
    }
}
