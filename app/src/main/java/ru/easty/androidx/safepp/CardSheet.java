package ru.easty.androidx.safepp;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Locale;
import ru.easty.androidx.safepp.database.FieldType;
import ru.easty.androidx.safepp.database.CardIcon;
import android.graphics.Typeface;
import android.graphics.Rect;
import android.view.Gravity;
import android.view.WindowInsets;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
import android.widget.ImageButton;

import android.text.InputType;
import android.text.method.PasswordTransformationMethod;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import ru.easty.androidx.safepp.database.Card;
import ru.easty.androidx.safepp.database.CardField;

final class CardSheet {
    private enum Template {
        LOGIN(R.string.account_login, R.string.login_name, R.string.secret_password, R.string.website),
        PAYMENT(R.string.bank_card, R.string.card_number, R.string.holder, R.string.expires, R.string.security_code),
        ACCOUNT(R.string.bank_account, R.string.bank, R.string.account_number, R.string.bank_code),
        PASSPORT(R.string.passport, R.string.full_name, R.string.passport_number, R.string.issuer, R.string.issue_date),
        NOTE(R.string.note, R.string.text_note),
        CUSTOM(R.string.custom, 0);

        final int title;
        final int[] labels;
        Template(int title, int... labels) {
            this.title = title;
            this.labels = labels;
        }
    }

    private final Activity activity;
    private final SafeApplication app;
    private AlertDialog popup;
    private final View screen;
    private final LinearLayout body;
    private final ScrollView scroll;
    private final TextView heading;
    private final ImageButton iconButton;
    private final Button primary;
    private final OnBackInvokedCallback back = this::goBack;
    private boolean visible;
    private AttachmentPanel files;
    private EditText title;
    private LinearLayout rows;
    private int scrollY;

    CardSheet(Activity activity, SafeApplication app) {
        this.activity = activity;
        this.app = app;
        screen = activity.findViewById(R.id.card_screen);
        body = activity.findViewById(R.id.card_body);
        scroll = activity.findViewById(R.id.card_scroll);
        heading = activity.findViewById(R.id.card_heading);
        iconButton = activity.findViewById(R.id.card_icon_button);
        primary = activity.findViewById(R.id.card_action);
        activity.findViewById(R.id.card_back).setOnClickListener(v -> goBack());
    }

    private int dp(int size) {
        return Math.round(size * activity.getResources().getDisplayMetrics().density);
    }

    private void goBack() {
        if (app.fileBusy) return;
        if (app.editing) discard();
        else close();
    }

    void chooseTemplate() {
        app.choosingTemplate = true;
        render();
    }

    private void templates() {
        heading.setText(R.string.new_card);
        primary.setVisibility(View.GONE);
        for (Template template : Template.values()) {
            Button option = action(template.title, v -> create(template));
            CardIcons.show(option, template.name(), null);
            option.setCompoundDrawablePadding(dp(16));
            option.setTextSize(17);
            option.setTextColor(activity.getColor(R.color.ink));
            option.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            option.setMinHeight(dp(60));
            body.addView(option);
        }
    }

    private void create(Template template) {
        app.choosingTemplate = false;
        dismiss();
        scrollY = 0;
        String id = UUID.randomUUID().toString();
        String parent = app.current() == null ? null : app.current().id;
        app.message = R.string.blank;
        app.selected = new Card(id, parent, "", template.name());
        app.editing = true;
        List<CardField> fields = new ArrayList<>();
        for (int label : template.labels) {
            boolean secret = label == R.string.secret_password || label == R.string.security_code
                    || label == R.string.card_number || label == R.string.account_number
                    || label == R.string.passport_number;
            FieldType type = label == R.string.issue_date ? FieldType.DATE
                    : label == R.string.expires ? FieldType.EXPIRY
                    : label == R.string.security_code ? FieldType.NUMBER : FieldType.TEXT;
            fields.add(new CardField(id, fields.size(), label == 0 ? "" : activity.getString(label), "", secret, type));
        }
        app.fields = fields;
        render();
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private Button action(int label, View.OnClickListener click) {
        Button button = new Button(activity, null, 0, R.style.VaultAction);
        button.setText(label);
        button.setAllCaps(false);
        button.setOnClickListener(click);
        return button;
    }

    private EditText input(int hint, String initial, boolean multiline) {
        EditText text = new EditText(activity);
        text.setHint(hint);
        text.setSaveEnabled(false);
        text.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        text.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        text.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                | (multiline ? InputType.TYPE_TEXT_FLAG_MULTI_LINE : 0));
        text.setText(initial);
        return text;
    }

    private Locale locale() {
        return activity.getResources().getConfiguration().getLocales().get(0);
    }

    private void display(CardField field) {
        String formatted = field.type.display(field.value, locale());
        LinearLayout box = column();
        int gap = (int) (12 * activity.getResources().getDisplayMetrics().density);
        box.setPadding(0, gap, 0, gap);
        TextView label = new TextView(activity);
        label.setText(field.label);
        label.setTextColor(activity.getColor(R.color.accent));
        label.setTypeface(null, Typeface.BOLD);
        box.addView(label);
        TextView value = new TextView(activity);
        value.setTextSize(18);
        boolean masked = field.secret && !field.value.isEmpty();
        value.setText(masked ? "••••••••" : formatted);
        ImageButton eye = null;
        if (masked) {
            eye = control(R.drawable.ic_eye_off, R.string.reveal, v -> {
                boolean hide = v.isSelected();
                v.setSelected(!hide);
                value.setText(hide ? "••••••••" : formatted);
                updateEye((ImageButton) v, hide, false);
            });
        }
        ImageButton copy = control(R.drawable.ic_copy, R.string.copy,
                v -> app.clipboard.copy(formatted));
        enable(copy, !field.value.isEmpty());
        box.addView(valueLine(value, eye, copy));
        rows.addView(box);
    }

    private LinearLayout valueLine(TextView value, ImageButton eye, ImageButton copy) {
        LinearLayout line = new LinearLayout(activity);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.addView(value, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        if (eye != null) line.addView(eye);
        line.addView(copy);
        return line;
    }

    private void updateEye(ImageButton button, boolean hidden, boolean editor) {
        button.setImageResource(hidden ? R.drawable.ic_eye_off : R.drawable.ic_eye);
        int description = editor ? (hidden ? R.string.unmask_default : R.string.secret)
                : (hidden ? R.string.reveal : R.string.conceal);
        button.setContentDescription(activity.getString(description));
        button.setTooltipText(activity.getString(description));
    }

    private ImageButton control(int icon, int description, View.OnClickListener click) {
        ImageButton button = new ImageButton(activity, null, android.R.attr.borderlessButtonStyle);
        button.setImageResource(icon);
        button.setContentDescription(activity.getString(description));
        button.setTooltipText(activity.getString(description));
        button.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
        button.setPadding(dp(10), dp(10), dp(10), dp(10));
        button.setOnClickListener(click);
        return button;
    }

    private void enable(View button, boolean enabled) {
        button.setEnabled(enabled);
        button.setAlpha(enabled ? 1f : 0.25f);
    }

    private void refreshControls() {
        for (int i = 0; i < rows.getChildCount(); i++) {
            FieldRow row = (FieldRow) rows.getChildAt(i);
            enable(row.up, i > 0);
            enable(row.down, i + 1 < rows.getChildCount());
            enable(row.remove, rows.getChildCount() > 1);
        }
    }

    private final class FieldRow extends LinearLayout {
        final TextView label;
        final EditText value;
        final android.text.method.KeyListener textInput;
        boolean secret;
        final ImageButton eye;
        final ImageButton generate;
        FieldType type;
        LocalDate date;
        final ImageButton up, down, remove;

        FieldRow(String name, String content, boolean hidden, FieldType initialType) {
            super(CardSheet.this.activity);
            setOrientation(VERTICAL);
            setPadding(0, dp(16), 0, 0);
            LinearLayout header = new LinearLayout(activity);
            header.setGravity(Gravity.CENTER_VERTICAL);
            header.setBackgroundResource(R.drawable.field_header);
            header.setPaddingRelative(dp(14), 0, 0, 0);
            label = new TextView(activity);
            label.setText(name);
            label.setHint(R.string.field_label);
            label.setTextColor(activity.getColor(R.color.accent));
            label.setTypeface(null, Typeface.BOLD);
            label.setTextSize(16);
            label.setAccessibilityHeading(true);
            header.addView(label, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
            header.addView(control(R.drawable.ic_pencil, R.string.rename_field, v -> rename()));
            addView(header);

            value = input(R.string.field_value, content, true);
            textInput = value.getKeyListener();
            value.setMinHeight(dp(52));
            value.setId(View.generateViewId());
            label.setLabelFor(value.getId());
            eye = control(R.drawable.ic_eye, R.string.secret, v -> mask(!secret));
            secret = hidden;
            ImageButton copy = control(R.drawable.ic_copy, R.string.copy,
                    v -> app.clipboard.copy(value.getText().toString()));
            enable(copy, value.length() > 0);
            value.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
                @Override public void afterTextChanged(Editable s) {
                    if (type == FieldType.EXPIRY && s.length() == 4 && s.toString().matches("[0-9]{4}")) {
                        s.insert(2, "/");
                    }
                    enable(copy, s.length() > 0);
                }
            });
            addView(valueLine(value, eye, copy));
            LinearLayout actions = new LinearLayout(activity);
            actions.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
            up = control(R.drawable.ic_arrow_up, R.string.move_up, v -> move(-1));
            down = control(R.drawable.ic_arrow_down, R.string.move_down, v -> move(1));
            remove = control(R.drawable.ic_remove_field, R.string.remove_field, v -> {
                rows.removeView(this);
                refreshControls();
            });
            generate = control(R.drawable.ic_generate, R.string.generator, v -> {
                popup = new PasswordDialog(activity, value.length() > 0, generated -> {
                    if (!visible || !app.editing || getParent() != rows) return;
                    mask(true);
                    value.setText(generated, 0, generated.length);
                    value.setSelection(value.length());
                    bringIntoView();
                }).show();
            });
            actions.addView(generate);
            actions.addView(new View(activity), new LayoutParams(0, 1, 1));
            actions.addView(up);
            actions.addView(down);
            actions.addView(remove);
            addView(actions);
            setType(initialType, content);
        }

        private String storedValue() {
            if (type == FieldType.DATE) return date == null ? "" : date.toString();
            return value.getText().toString();
        }

        private void setType(FieldType next, String content) {
            type = next;
            boolean calendar = type == FieldType.DATE;
            date = calendar && !content.isEmpty() ? LocalDate.parse(content) : null;
            value.setText(type.display(content, locale()));
            value.setHint(calendar ? R.string.choose_date : type == FieldType.NUMBER
                    ? R.string.type_number : type == FieldType.EXPIRY ? R.string.expiry_hint : R.string.field_value);
            value.setError(null);
            value.setKeyListener(calendar ? null : textInput);
            value.setLongClickable(!calendar);
            value.setFocusableInTouchMode(!calendar);
            value.setFocusable(!calendar);
            value.setCursorVisible(!calendar);
            value.setOnClickListener(calendar ? v -> pickDate() : null);
            value.setCompoundDrawablesRelativeWithIntrinsicBounds(calendar ? R.drawable.ic_calendar : 0, 0, 0, 0);
            value.setCompoundDrawablePadding(dp(8));
            generate.setVisibility(type == FieldType.TEXT ? View.VISIBLE : View.GONE);
            mask(secret);
        }

        private void pickDate() {
            LocalDate start = date == null ? LocalDate.now() : date;
            DatePickerDialog picker = new DatePickerDialog(activity,
                    (widget, year, month, day) -> setType(FieldType.DATE, LocalDate.of(year, month + 1, day).toString()),
                    start.getYear(), start.getMonthValue() - 1, start.getDayOfMonth());
            popup = picker;
            picker.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            picker.setButton(AlertDialog.BUTTON_NEUTRAL, activity.getString(R.string.clear_date),
                    (d, which) -> setType(FieldType.DATE, ""));
            picker.show();
        }

        private void rename() {
            EditText input = input(R.string.field_label, label.getText().toString(), false);
            input.setSingleLine();
            input.selectAll();
            LinearLayout box = column();
            box.setPadding(dp(20), dp(8), dp(20), 0);
            box.addView(input);
            TextView caption = new TextView(activity);
            caption.setText(R.string.field_type);
            box.addView(caption);
            var selector = FieldTypes.selector(activity, type);
            box.addView(selector);
            TextView issue = new TextView(activity);
            issue.setTextColor(activity.getColor(R.color.error));
            box.addView(issue);
            ScrollView options = new ScrollView(activity);
            options.addView(box);
            AlertDialog dialog = new AlertDialog.Builder(activity)
                    .setTitle(R.string.rename_field).setView(options)
                    .setNegativeButton(R.string.cancel, null)
                    .setPositiveButton(R.string.save, null).create();
            popup = dialog;
            dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
            input.requestFocus();
            dialog.show();
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String text = input.getText().toString().strip();
                if (text.isEmpty()) {
                    invalid(input);
                    return;
                }
                FieldType next = FieldType.values()[selector.getSelectedItemPosition()];
                String content = storedValue();
                if (next != type && next == FieldType.DATE && !content.isEmpty()) {
                    LocalDate parsed = FieldType.date(content, ZoneId.systemDefault());
                    if (parsed == null) {
                        issue.setText(R.string.invalid_date);
                        return;
                    }
                    content = parsed.toString();
                }
                if (next != type && next == FieldType.NUMBER && !FieldType.numeric(content)) {
                    issue.setText(R.string.invalid_number);
                    return;
                }
                if (next != type && next == FieldType.EXPIRY) {
                    content = FieldType.expiry(content, type, ZoneId.systemDefault());
                    if (content == null) {
                        issue.setText(R.string.invalid_expiry);
                        return;
                    }
                }
                if (type != next) setType(next, content);
                if (getParent() == null) {
                    rows.addView(this);
                    refreshControls();
                }
                label.setText(text);
                dialog.dismiss();
                bringIntoView();
            });
        }

        private void bringIntoView() {
            post(() -> requestRectangleOnScreen(new Rect(0, 0, getWidth(),
                    Math.min(getHeight(), scroll.getHeight()))));
        }

        private void mask(boolean hidden) {
            secret = hidden;
            updateEye(eye, hidden, true);
            int start = value.getSelectionStart();
            int end = value.getSelectionEnd();
            int keyboard = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                    | InputType.TYPE_TEXT_FLAG_MULTI_LINE | (hidden ? InputType.TYPE_TEXT_VARIATION_PASSWORD : 0);
            if (type == FieldType.NUMBER) {
                keyboard = InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED
                        | InputType.TYPE_NUMBER_FLAG_DECIMAL | (hidden ? InputType.TYPE_NUMBER_VARIATION_PASSWORD : 0);
            }
            if (type == FieldType.EXPIRY) {
                keyboard = InputType.TYPE_CLASS_NUMBER | (hidden ? InputType.TYPE_NUMBER_VARIATION_PASSWORD : 0);
            }
            // A numeric key listener would silently strip pasted signs or decimal separators.
            value.setRawInputType(keyboard);
            value.setTransformationMethod(hidden ? PasswordTransformationMethod.getInstance() : null);
            if (start >= 0 && end >= 0) value.setSelection(start, end);
        }

        private void move(int delta) {
            int target = rows.indexOfChild(this) + delta;
            if (target < 0 || target >= rows.getChildCount()) return;
            rows.removeView(this);
            rows.addView(this, target);
            refreshControls();
            bringIntoView();
        }
    }

    private boolean snapshot(boolean validate) {
        String name = title.getText().toString();
        if (validate && name.isBlank()) return invalid(title);
        Card card = app.selected;
        List<CardField> fields = new ArrayList<>();
        for (int i = 0; i < rows.getChildCount(); i++) {
            FieldRow row = (FieldRow) rows.getChildAt(i);
            String label = row.label.getText().toString();
            if (validate && label.isBlank()) {
                row.rename();
                return false;
            }
            String stored = row.storedValue();
            if (validate && !row.type.valid(stored)) {
                row.value.requestFocus();
                row.value.setError(activity.getString(row.type == FieldType.EXPIRY
                        ? R.string.invalid_expiry : R.string.invalid_number));
                return false;
            }
            fields.add(new CardField(card.id, i, validate ? label.strip() : label,
                    stored, row.secret, row.type));
        }
        app.selected = new Card(card.id, card.folderId, validate ? name.strip() : name, card.template, iconKey);
        app.fields = fields;
        return true;
    }

    private boolean invalid(EditText text) {
        text.requestFocus();
        text.setError(activity.getString(R.string.field_required));
        return false;
    }

    private String iconKey;

    private void chooseIcon() {
        CardIcon current = CardIcon.named(iconKey);
        popup = new IconPicker(activity).show(current == null ? CardIcon.forTemplate(app.selected.template) : current,
                R.string.default_icon, this::setIcon);
    }

    private void setIcon(String key) {
        iconKey = key;
        iconButton.setImageResource(CardIcons.resolve(app.selected.template, key));
    }

    private void save(boolean showFiles) {
        if (!snapshot(true)) return;
        Card card = app.selected;
        List<CardField> fields = app.fields;
        scrollY = 0;
        dismiss();
        app.folders(session -> {
            session.saveCard(card, fields);
            return true;
        }, showFiles ? card : null);
    }

    private void close() {
        app.closeCard();
        scrollY = 0;
        dismiss();
    }

    private void discard() {
        popup = new AlertDialog.Builder(activity).setMessage(R.string.discard)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.discard_yes, (dialog, which) -> close()).show();
    }

    private void dismiss() {
        if (!visible) return;
        activity.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(back);
        if (screen.getWindowInsetsController() != null) {
            screen.getWindowInsetsController().hide(WindowInsets.Type.ime());
        }
        visible = false;
        screen.setVisibility(View.GONE);
        activity.findViewById(R.id.browser).setVisibility(
                app.state() == SafeApplication.State.OPEN ? View.VISIBLE : View.GONE);
        if (files != null) files.dispose();
        files = null;
        body.removeAllViews();
        primary.setOnClickListener(null);
        heading.setText(null);
        screen.findViewById(R.id.card_icon_slot).setVisibility(View.GONE);
        iconButton.setImageDrawable(null);
        rows = null;
        title = null;
    }

    void hide() {
        if (popup != null) popup.dismiss();
        popup = null;
        if (visible && app.editing && app.selected != null) snapshot(false);
        scrollY = app.selected == null ? 0 : scroll.getScrollY();
        dismiss();
    }

    void render() {
        if (app.loading || (!app.choosingTemplate && app.selected == null)) return;
        activity.findViewById(R.id.browser).setVisibility(View.GONE);
        primary.setEnabled(!app.fileBusy);
        primary.setAlpha(app.fileBusy ? .5f : 1f);
        if (visible) {
            if (files != null) files.refresh();
            return;
        }
        visible = true;
        screen.setVisibility(View.VISIBLE);
        activity.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT, back);
        scroll.scrollTo(0, 0);
        if (app.choosingTemplate) {
            templates();
            return;
        }
        boolean editing = app.editing;
        setIcon(app.selected.icon);
        screen.findViewById(R.id.card_icon_slot).setVisibility(View.VISIBLE);
        screen.findViewById(R.id.card_icon_pencil).setVisibility(editing ? View.VISIBLE : View.GONE);
        iconButton.setOnClickListener(editing ? v -> chooseIcon() : null);
        iconButton.setClickable(editing);
        iconButton.setFocusable(editing);
        String hint = editing ? activity.getString(R.string.choose_icon) : null;
        iconButton.setContentDescription(hint);
        iconButton.setTooltipText(hint);
        iconButton.setImportantForAccessibility(editing ? View.IMPORTANT_FOR_ACCESSIBILITY_YES
                : View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        heading.setText(editing ? activity.getString(app.selected.title.isEmpty()
                ? R.string.new_card : R.string.edit_card) : app.selected.title);
        primary.setVisibility(View.VISIBLE);
        primary.setText(editing ? R.string.save : R.string.edit_card);
        primary.setOnClickListener(v -> {
            if (editing) save(false);
            else {
                dismiss();
                scrollY = 0;
                app.editing = true;
                render();
            }
        });
        if (app.message == R.string.card_error) {
            TextView error = new TextView(activity);
            error.setText(R.string.card_error);
            error.setTextColor(activity.getColor(R.color.error));
            body.addView(error);
        }
        if (editing) {
            title = input(R.string.card_title, app.selected.title, false);
            title.setTextSize(21);
            body.addView(title);
        }
        rows = column();
        body.addView(rows);
        for (CardField field : app.fields) {
            if (editing) rows.addView(new FieldRow(field.label, field.value, field.secret, field.type));
            else display(field);
        }
        if (editing) {
            refreshControls();
            body.addView(action(R.string.add_field, v -> new FieldRow("", "", false, FieldType.TEXT).rename()));
            body.addView(action(R.string.save_attach, v -> save(true)));
        } else {
            files = new AttachmentPanel(activity, app);
            body.addView(files);
        }
        int target = scrollY;
        boolean toFiles = app.focusAttachments && files != null;
        app.focusAttachments = false;
        LinearLayout currentRows = rows;
        scroll.post(() -> {
            if (rows == currentRows) scroll.scrollTo(0, toFiles ? files.getTop() : target);
        });
    }
}
