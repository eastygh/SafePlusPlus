package ru.easty.androidx.safepp;

import android.app.Activity;
import android.app.LocaleManager;
import android.os.LocaleList;
import android.os.CancellationSignal;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import static android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.AdapterView;
import ru.easty.androidx.safepp.database.FieldType;

public final class MainActivity extends Activity {
    private static final int BACKUP = 107, RESTORE = 108;
    private android.net.Uri backupFile;
    private boolean restoring;
    private static final int XML_IMPORT = 106;
    private static final String PREFS = "appearance";
    private static final String MODE = "mode";
    private static final int[] LABELS = {R.string.system, R.string.light, R.string.dark};
    private int mode;
    private SafeApplication app;
    private FolderBrowser browser;
    private EditText password, repeat;
    private TextView error;
    private AlertDialog dialogWindow;
    private CancellationSignal prompt;
    private boolean resumed;
    private final Runnable renderScreen = this::render;

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        mode = base.getSharedPreferences(PREFS, MODE_PRIVATE).getInt(MODE, 0);
        if (mode < 0 || mode >= LABELS.length) mode = 0;
        if (mode != 0) {
            Configuration config = new Configuration();
            config.uiMode = mode == 1 ? Configuration.UI_MODE_NIGHT_NO : Configuration.UI_MODE_NIGHT_YES;
            applyOverrideConfiguration(config);
        }
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        setContentView(R.layout.activity_main);
        app = (SafeApplication) getApplication();
        browser = new FolderBrowser(this, app);
        password = findViewById(R.id.password);
        repeat = findViewById(R.id.repeat);
        error = findViewById(R.id.error);
        findViewById(R.id.menu_button).setOnClickListener(this::showMenu);
        findViewById(R.id.bio).setOnClickListener(v -> biometric());
        findViewById(R.id.create).setOnClickListener(v -> submit());
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused && app != null) app.clipboard.check();
    }

    private void showMenu(View anchor) {
        ActionMenu menu = new ActionMenu(this);
        boolean open = app.state() == SafeApplication.State.OPEN;
        if (open || app.canRestore()) {
            menu.section(R.string.menu_vault);
            if (app.canSwitch()) menu.add(R.string.switch_vault, R.drawable.ic_folder, true, () -> {
                if (!app.canSwitch()) return;
                dialogWindow = new AlertDialog.Builder(this).setTitle(R.string.switch_vault)
                        .setSingleChoiceItems(app.vaultLabels(), app.selectedVault(), (dialog, index) -> {
                            dialog.dismiss();
                            if (prompt != null) prompt.cancel();
                            password.getText().clear();
                            repeat.getText().clear();
                            app.switchVault(index);
                        }).setNegativeButton(R.string.cancel, null).show();
            });
            if (open) menu.add(R.string.rename_vault, R.drawable.ic_pencil, true, this::renameVault);
            menu.add(R.string.backup_menu, R.drawable.ic_backup, !open || app.canCreateAnother(), this::showBackupMenu);
            if (open && app.query == null && app.selected == null && !app.choosingTemplate) {
                menu.add(R.string.xml_import, R.drawable.ic_import, !app.loading && !app.fileBusy, () -> {
                    Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                            .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
                    try {
                        startActivityForResult(intent, XML_IMPORT);
                    } catch (android.content.ActivityNotFoundException e) {
                        android.widget.Toast.makeText(this, R.string.file_error, android.widget.Toast.LENGTH_LONG).show();
                    }
                });
            }
        }
        if (open || app.state() == SafeApplication.State.LOCKED) {
            menu.section(R.string.menu_security);
            int label = open && app.enabled ? R.string.disable
                    : !open && !app.enabled ? R.string.enable : R.string.bio_settings;
            menu.add(label, R.drawable.ic_fingerprint, true, () -> {
                if (label == R.string.disable) {
                    if (app.state() == SafeApplication.State.OPEN) app.disableBiometrics();
                } else if (label == R.string.enable) {
                    biometric();
                } else {
                    int status = biometricStatus();
                    int message = status == BiometricManager.BIOMETRIC_SUCCESS
                            ? (open ? R.string.bio_off : R.string.bio_on)
                            : biometricIssue(status);
                    dialogWindow = new AlertDialog.Builder(this).setTitle(R.string.bio_settings)
                            .setMessage(message).setPositiveButton(android.R.string.ok, null).show();
                }
            });
        }
        if (open) {
            menu.add(R.string.auto_lock, R.drawable.ic_lock, true, () -> {
                dialogWindow = new AlertDialog.Builder(this).setTitle(R.string.background_delay)
                        .setSingleChoiceItems(R.array.lock_delays, app.delayIndex(), (dialog, index) -> {
                            app.setDelay(index);
                            dialog.dismiss();
                        }).setNegativeButton(R.string.cancel, null).show();
            });
            menu.add(R.string.clipboard_settings, R.drawable.ic_copy, true, () -> {
                dialogWindow = new AlertDialog.Builder(this).setTitle(R.string.clipboard_delay)
                        .setSingleChoiceItems(R.array.clipboard_delays, app.clipboard.index(), (dialog, index) -> {
                            app.clipboard.select(index);
                            dialog.dismiss();
                        }).setNegativeButton(R.string.cancel, null).show();
            });
        }
        menu.section(R.string.menu_display);
        menu.add(R.string.appearance, R.drawable.ic_palette, true, this::chooseTheme);
        menu.add(R.string.language, R.drawable.ic_globe, true, this::chooseLanguage);
        if (open) menu.add(R.string.danger_zone, R.drawable.ic_warning, app.canCreateAnother(), this::showDangerZone);
        dialogWindow = menu.show();
    }

    private void renameVault() {
        if (app.state() != SafeApplication.State.OPEN) return;
        EditText input = new EditText(this);
        input.setSingleLine();
        input.setSaveEnabled(false);
        input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(60)});
        input.setHint(R.string.vault_name);
        input.setText(app.vaultName());
        input.selectAll();
        int pad = Math.round(24 * getResources().getDisplayMetrics().density);
        LinearLayout box = new LinearLayout(this);
        box.setPadding(pad, 0, pad, 0);
        box.addView(input, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(R.string.rename_vault)
                .setMessage(R.string.vault_name_hint).setView(box)
                .setNegativeButton(R.string.cancel, null).setPositiveButton(R.string.save, null).create();
        dialogWindow = dialog;
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
        input.requestFocus();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String name = input.getText().toString().strip();
            if (name.isBlank()) input.setError(getString(R.string.vault_name));
            else if (!app.renameVault(name)) input.setError(getString(R.string.vault_name_taken));
            else dialog.dismiss();
        });
    }

    private void showBackupMenu() {
        boolean hasVault = app.state() == SafeApplication.State.OPEN || app.state() == SafeApplication.State.LOCKED;
        String[] actions = hasVault ? new String[]{getString(R.string.backup), getString(R.string.restore)}
                : new String[]{getString(R.string.restore)};
        dialogWindow = new AlertDialog.Builder(this).setTitle(R.string.backup_menu)
                .setAdapter(new android.widget.ArrayAdapter<>(this, R.layout.action_row, actions), (d, index) -> {
                    boolean restore = !hasVault || index == 1;
                    dialogWindow = new AlertDialog.Builder(this)
                            .setTitle(restore ? R.string.restore : R.string.backup)
                            .setMessage(restore ? R.string.restore_info : R.string.backup_info)
                            .setNegativeButton(R.string.cancel, null)
                            .setPositiveButton(android.R.string.ok, (dialog, which) -> pickBackup(restore)).show();
                }).setNegativeButton(R.string.cancel, null).show();
    }

    private void pickBackup(boolean restore) {
        if (prompt != null) prompt.cancel();
        if (app.canCreateAnother()) app.lock();
        if (!app.canRestore()) return;
        password.getText().clear();
        repeat.getText().clear();
        Intent intent = new Intent(restore ? Intent.ACTION_OPEN_DOCUMENT : Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType(restore ? "*/*" : "application/octet-stream");
        if (!restore) intent.putExtra(Intent.EXTRA_TITLE, "SafePlusPlus-" +
                java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern(
                        "yyyyMMdd-HHmmss", java.util.Locale.ROOT)) + ".sppb");
        try {
            startActivityForResult(intent, restore ? RESTORE : BACKUP);
        } catch (android.content.ActivityNotFoundException failure) {
            error.setText(R.string.file_error);
        }
    }

    private void backupPassword() {
        var file = backupFile;
        backupFile = null;
        boolean restore = restoring;
        app.takeBiometricRequest();
        EditText input = new EditText(this);
        input.setHint(R.string.password);
        input.setSingleLine();
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        input.setSaveEnabled(false);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(restore ? R.string.restore : R.string.backup)
                .setMessage(restore ? R.string.restore_password : R.string.backup_password)
                .setView(input).setNegativeButton(R.string.cancel, null)
                .setPositiveButton(restore ? R.string.restore : R.string.backup, null).create();
        dialogWindow = dialog;
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.setOnDismissListener(d -> input.getText().clear());
        dialog.show();
        input.requestFocus();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (input.length() == 0) {
                input.setError(getString(R.string.empty));
                return;
            }
            char[] chars = new char[input.length()];
            input.getText().getChars(0, chars.length, chars, 0);
            input.getText().clear();
            dialog.dismiss();
            app.transferBackup(file, restore, chars);
        });
    }

    private void showDangerZone() {
        if (!app.canCreateAnother()) return;
        dialogWindow = new AlertDialog.Builder(this).setTitle(R.string.danger_zone)
                .setAdapter(new android.widget.ArrayAdapter<>(this, R.layout.action_row, new String[]{getString(R.string.new_vault)}), (dialog, index) -> {
                    dialogWindow = new AlertDialog.Builder(this).setTitle(R.string.new_vault)
                            .setMessage(R.string.new_vault_warning)
                            .setNegativeButton(R.string.cancel, null)
                            .setPositiveButton(R.string.new_vault, (d, which) -> {
                                password.getText().clear();
                                repeat.getText().clear();
                                app.startNewVault();
                            }).show();
                }).setNegativeButton(R.string.cancel, null).show();
    }

    private int biometricStatus() {
        return getSystemService(BiometricManager.class).canAuthenticate(BIOMETRIC_STRONG);
    }

    private void chooseTheme() {
        String[] options = {getString(LABELS[0]), getString(LABELS[1]), getString(LABELS[2])};
        dialogWindow = new AlertDialog.Builder(this).setTitle(R.string.appearance)
                .setSingleChoiceItems(options, mode, (dialog, selected) -> {
                    dialog.dismiss();
                    if (mode == selected) return;
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt(MODE, selected).apply();
                    recreate();
                }).show();
    }

    @Override protected void onStart() {
        super.onStart();
        app.foreground();
        app.screens.start(renderScreen);
    }

    @Override protected void onPostResume() {
        super.onPostResume();
        resumed = true;
        app.resumePicker();
        requestBiometricsOnEntry();
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, android.content.Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == BACKUP || requestCode == RESTORE) {
            backupFile = resultCode == RESULT_OK && data != null ? data.getData() : null;
            restoring = requestCode == RESTORE;
        } else if (requestCode == XML_IMPORT) {
            app.pickedXml(resultCode == RESULT_OK && data != null ? data.getData() : null);
        } else if (requestCode == AttachmentIO.PICK || requestCode == AttachmentIO.SAVE) {
            app.pickerResult(resultCode == RESULT_OK && data != null ? data.getData() : null);
        }
    }

    @Override protected void onPause() {
        resumed = false;
        super.onPause();
    }

    private void requestBiometricsOnEntry() {
        if (backupFile != null) {
            if (resumed && app.canRestore()) backupPassword();
            return;
        }
        if (resumed && app.takeBiometricRequest()
                && biometricStatus() == BiometricManager.BIOMETRIC_SUCCESS) {
            biometric();
        }
    }

    @Override protected void onStop() {
        app.screens.stop(renderScreen);
        if (dialogWindow != null) dialogWindow.dismiss();
        browser.hide();
        if (prompt != null) prompt.cancel();
        prompt = null;
        password.getText().clear();
        repeat.getText().clear();
        if (!isChangingConfigurations() && app.screens.isEmpty()) app.background();
        super.onStop();
    }

    @Override protected void onDestroy() {
        if (dialogWindow != null) dialogWindow.dismiss();
        super.onDestroy();
    }

    private void chooseLanguage() {
        LocaleManager locales = getSystemService(LocaleManager.class);
        LocaleList current = locales.getApplicationLocales();
        int selected = current.isEmpty() ? 0 : "ru".equals(current.get(0).getLanguage()) ? 1 : 2;
        String[] options = {getString(R.string.system_language), getString(R.string.russian),
                getString(R.string.english)};
        dialogWindow = new AlertDialog.Builder(this).setTitle(R.string.language)
                .setSingleChoiceItems(options, selected, (dialog, index) -> {
                    dialog.dismiss();
                    locales.setApplicationLocales(index == 0 ? LocaleList.getEmptyLocaleList()
                            : LocaleList.forLanguageTags(index == 1 ? "ru" : "en"));
                }).show();
    }

    private void showImportPreview() {
        var batch = app.previewXml;
        if (batch == null || (dialogWindow != null && dialogWindow.isShowing())) return;
        String summary = getString(R.string.xml_summary, batch.folders.size() - 1, batch.cards.size(),
                batch.fieldCount, batch.hidden, batch.descriptions, batch.typed);
        ScrollView scroll = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(getResources().getDisplayMetrics().density * 20);
        body.setPadding(pad, pad, pad, pad);
        scroll.addView(body);
        TextView info = new TextView(this);
        info.setText(summary + "\n" + getString(R.string.xml_icons, batch.explicitIcons, batch.suggestedIcons));
        body.addView(info);
        android.widget.RadioGroup destination = new android.widget.RadioGroup(this);
        int rootId = View.generateViewId();
        if (app.offerRoot) {
            TextView question = new TextView(this);
            question.setPadding(0, pad, 0, 0);
            question.setText(R.string.xml_root_question);
            body.addView(question);
            for (int label : new int[]{R.string.xml_root, R.string.xml_container}) {
                android.widget.RadioButton option = new android.widget.RadioButton(this);
                option.setId(label == R.string.xml_root ? rootId : View.generateViewId());
                option.setText(label);
                destination.addView(option);
            }
            body.addView(destination);
        } else {
            TextView target = new TextView(this);
            target.setText(R.string.xml_container);
            body.addView(target);
        }
        batch.types.forEach((code, group) -> {
            TextView label = new TextView(this);
            label.setPadding(0, pad, 0, 0);
            label.setText(getString(R.string.source_type, code, group.count()));
            body.addView(label);
            var spinner = FieldTypes.selector(this, group.type);
            body.addView(spinner);
            TextView warning = new TextView(this);
            warning.setTextColor(getColor(R.color.error));
            body.addView(warning);
            spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override public void onNothingSelected(AdapterView<?> parent) {}
                @Override public void onItemSelected(AdapterView<?> parent, View view, int index, long id) {
                    FieldType selected = FieldType.values()[index];
                    if (group.type != selected) group.assign(selected);
                    warning.setVisibility(group.fallback == 0 ? View.GONE : View.VISIBLE);
                    warning.setText(getString(R.string.kept_text, group.fallback));
                }
            });
        });
        dialogWindow = new AlertDialog.Builder(this).setTitle(R.string.xml_import)
                .setView(scroll)
                .setNegativeButton(R.string.cancel, (d, which) -> app.confirmXml(false, false))
                .setOnCancelListener(d -> app.confirmXml(false, false))
                .setPositiveButton(R.string.xml_confirm, (d, which) -> app.confirmXml(true, destination.getCheckedRadioButtonId() == rootId))
                .create();
        dialogWindow.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialogWindow.setOnDismissListener(d -> {
            if (dialogWindow == d) dialogWindow = null;
        });
        dialogWindow.show();
        if (app.offerRoot) {
            Button confirm = dialogWindow.getButton(AlertDialog.BUTTON_POSITIVE);
            confirm.setEnabled(false);
            destination.setOnCheckedChangeListener((group, checked) -> confirm.setEnabled(checked != View.NO_ID));
        }
    }

    private void render() {
        SafeApplication.State state = app.state();
        boolean setup = state == SafeApplication.State.EMPTY || state == SafeApplication.State.FAILED;
        boolean locked = state == SafeApplication.State.LOCKED;
        boolean open = state == SafeApplication.State.OPEN;
        browser.render(open);
        if (open) showImportPreview();
        findViewById(R.id.login).setVisibility(open ? View.GONE : View.VISIBLE);
        boolean busy = state == SafeApplication.State.CHECKING || state == SafeApplication.State.CREATING
                || state == SafeApplication.State.OPENING;
        findViewById(R.id.form).setVisibility(setup || locked || open ? View.VISIBLE : View.GONE);
        findViewById(R.id.progress).setVisibility(busy ? View.VISIBLE : View.GONE);
        repeat.setVisibility(setup ? View.VISIBLE : View.GONE);
        password.setVisibility(open ? View.GONE : View.VISIBLE);
        Button action = findViewById(R.id.create);
        action.setText(setup ? R.string.create : open ? R.string.lock : R.string.unlock);
        TextView title = findViewById(R.id.title);
        TextView detail = findViewById(R.id.detail);
        title.setText(switch (state) {
            case EMPTY, FAILED -> R.string.setup;
            case CREATING -> R.string.creating;
            case LOCKED -> R.string.locked;
            case OPENING -> R.string.opening;
            case OPEN -> R.string.opened;
            case UNAVAILABLE -> R.string.unavailable;
            case CHECKING -> R.string.blank;
        });
        detail.setText(setup ? R.string.warning : locked ? R.string.saved : R.string.blank);
        if (locked) detail.setText(app.vaultName());
        error.setText(state == SafeApplication.State.FAILED ? R.string.failed : app.message);
        Button bio = findViewById(R.id.bio);
        bio.setText(app.enabled ? R.string.biometric : R.string.enable);
        bio.setVisibility(locked ? View.VISIBLE : View.GONE);
        // Initial vault discovery may finish after onPostResume.
        requestBiometricsOnEntry();
    }

    private char[] takePassword() {
        char[] chars = new char[password.length()];
        password.getText().getChars(0, chars.length, chars, 0);
        password.getText().clear();
        repeat.getText().clear();
        return chars;
    }

    private void submit() {
        if (app.state() == SafeApplication.State.OPEN) {
            app.lock();
        } else if (password.length() == 0) {
            error.setText(R.string.empty);
            password.requestFocus();
        } else if (app.state() == SafeApplication.State.LOCKED) {
            app.open(takePassword(), null);
        } else if (!TextUtils.equals(password.getText(), repeat.getText())) {
            error.setText(R.string.mismatch);
            repeat.getText().clear();
            repeat.requestFocus();
        } else {
            app.create(takePassword());
        }
    }

    private static int biometricIssue(int status) {
        return switch (status) {
            case BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> R.string.no_enrollment;
            case BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE -> R.string.bio_busy;
            case BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED -> R.string.bio_update;
            default -> R.string.no_bio;
        };
    }

    private void biometric() {
        if (app.state() != SafeApplication.State.LOCKED) return;
        int status = biometricStatus();
        if (status != BiometricManager.BIOMETRIC_SUCCESS) {
            error.setText(biometricIssue(status));
            return;
        }
        boolean enroll = !app.enabled;
        if (enroll && password.length() == 0) {
            error.setText(R.string.empty);
            password.requestFocus();
            return;
        }
        if (prompt != null) prompt.cancel();
        CancellationSignal signal = new CancellationSignal();
        prompt = signal;
        app.prepare(enroll, cipher -> {
            if (signal.isCanceled()) return;
            if (cipher == null) {
                error.setText(R.string.bio_failed);
                return;
            }
            BiometricPrompt dialog = new BiometricPrompt.Builder(this)
                    .setTitle(getString(enroll ? R.string.enable : R.string.biometric))
                    .setAllowedAuthenticators(BIOMETRIC_STRONG)
                    .setNegativeButton(getString(R.string.cancel), getMainExecutor(),
                            (d, which) -> signal.cancel()).build();
            dialog.authenticate(new BiometricPrompt.CryptoObject(cipher), signal, getMainExecutor(),
                    new BiometricPrompt.AuthenticationCallback() {
                        @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                            if (signal.isCanceled() || result.getCryptoObject() == null
                                    || result.getCryptoObject().getCipher() != cipher) return;
                            if (!enroll) password.getText().clear();
                            app.open(enroll ? takePassword() : null, cipher);
                        }

                        @Override public void onAuthenticationError(int code, CharSequence message) {
                            if (!signal.isCanceled()) error.setText(message);
                        }
                    });
        });
    }
}
