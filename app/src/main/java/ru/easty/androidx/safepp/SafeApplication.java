package ru.easty.androidx.safepp;

import android.app.Application;
import ru.easty.androidx.safepp.importer.SafeBoxXml;
import android.graphics.Bitmap;
import android.net.Uri;
import ru.easty.androidx.safepp.database.Attachment;
import android.os.Handler;
import android.os.SystemClock;
import ru.easty.androidx.safepp.vault.AutoLock;
import android.os.Looper;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.UUID;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Collections;
import java.util.function.Predicate;
import ru.easty.androidx.safepp.database.Folder;
import ru.easty.androidx.safepp.database.Card;
import ru.easty.androidx.safepp.database.CardField;
import ru.easty.androidx.safepp.vault.VaultSession;
import ru.easty.androidx.safepp.vault.VaultSearch;
import javax.crypto.Cipher;
import java.util.function.Consumer;
import ru.easty.androidx.safepp.vault.BiometricKey;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import ru.easty.androidx.safepp.vault.VaultManager;
import ru.easty.androidx.safepp.vault.VaultNames;
import java.util.Map;
import java.util.HashMap;

public final class SafeApplication extends Application {
    enum State { CHECKING, EMPTY, CREATING, LOCKED, OPENING, OPEN, FAILED, UNAVAILABLE }

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    VaultClipboard clipboard;
    private VaultManager manager;
    private UUID id;
    private VaultSession session;
    private final ArrayDeque<Folder> path = new ArrayDeque<>();
    List<Folder> children = Collections.emptyList();
    List<Card> cards = Collections.emptyList();
    Card selected;
    List<CardField> fields = Collections.emptyList();
    boolean editing;
    boolean choosingTemplate;
    boolean loading;

    List<Attachment> attachments = Collections.emptyList();
    boolean fileBusy;
    boolean focusAttachments;
    int fileMessage = R.string.blank;
    private String pendingCard, pendingExport;
    private Uri destination;
    private boolean returned;

    // Retain only identifiers across the system picker, never an open vault or its keys.
    void startPicker(String exportId) {
        pendingCard = selected.id;
        pendingExport = exportId;
        returned = false;
        destination = null;
    }

    void cancelPicker() {
        pendingCard = pendingExport = null;
        returned = false;
        destination = null;
    }

    void pickerResult(Uri uri) {
        if (pendingCard == null) return;
        destination = uri;
        returned = true;
    }

    private Uri xmlSource;
    SafeBoxXml previewXml;
    boolean offerRoot;

    boolean canRestore() {
        return state == State.EMPTY || state == State.FAILED || state == State.LOCKED;
    }

    void transferBackup(Uri uri, boolean restore, char[] password) {
        if (!canRestore() || (!restore && state != State.LOCKED)) {
            Arrays.fill(password, (char) 0);
            return;
        }
        State previous = state;
        generation++;
        firstScreenPending = false;
        message = R.string.blank;
        cancelPicker();
        xmlSource = null;
        update(State.CHECKING);
        worker.execute(() -> {
            try {
                if (!"content".equals(uri.getScheme())) throw new IOException();
                if (restore) {
                    UUID restored;
                    try (var input = getContentResolver().openInputStream(uri)) {
                        if (input == null) throw new IOException();
                        restored = manager.restore(password, input);
                    }
                    select(restored);
                } else {
                    try (var output = getContentResolver().openOutputStream(uri, "wt")) {
                        if (output == null) throw new IOException();
                        manager.backup(id, password, output);
                    }
                }
                main.post(() -> {
                    firstScreenPending = false;
                    update(State.LOCKED);
                    android.widget.Toast.makeText(this, restore ? R.string.restore_done : R.string.backup_done,
                            android.widget.Toast.LENGTH_LONG).show();
                });
            } catch (IOException | GeneralSecurityException | RuntimeException | LinkageError failure) {
                main.post(() -> {
                    firstScreenPending = false;
                    message = restore ? R.string.restore_failed : R.string.backup_failed;
                    update(previous == State.FAILED ? State.EMPTY : previous);
                });
            } finally {
                Arrays.fill(password, (char) 0);
            }
        });
    }

    void pickedXml(Uri source) {
        xmlSource = source;
    }

    private void readXml(Uri source) {
        fileBusy = true;
        int token = ++generation;
        update(State.OPEN);
        worker.execute(() -> {
            try {
                if (!"content".equals(source.getScheme())) throw new IOException();
                SafeBoxXml batch;
                try (var stream = getContentResolver().openInputStream(source)) {
                    if (stream == null) throw new IOException();
                    String name = getString(R.string.xml_folder) + " · "
                            + java.time.LocalDateTime.now().format(
                                    java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
                    batch = SafeBoxXml.read(stream, name, getString(R.string.xml_description));
                }
                boolean empty = session.vaultEmpty();
                main.post(() -> {
                    if (token != generation) return;
                    fileBusy = false;
                    offerRoot = empty;
                    previewXml = batch;
                    message = R.string.blank;
                    update(State.OPEN);
                });
            } catch (IOException | RuntimeException error) {
                main.post(() -> importFailed(token, R.string.xml_invalid));
            }
        });
    }

    private void importFailed(int token, int reason) {
        if (token != generation) return;
        fileBusy = false;
        message = reason;
        update(State.OPEN);
    }

    void confirmXml(boolean accept, boolean root) {
        SafeBoxXml batch = previewXml;
        previewXml = null;
        if (!accept || batch == null || state != State.OPEN || fileBusy) return;
        fileBusy = true;
        int token = ++generation;
        update(State.OPEN);
        worker.execute(() -> {
            try {
                session.importXml(batch, root, () -> generation != token);
                main.post(() -> {
                    if (token != generation) return;
                    fileBusy = false;
                    path.clear();
                    if (!root) path.push(batch.folders.get(0));
                    children = Collections.emptyList();
                    cards = Collections.emptyList();
                    folders(null);
                });
            } catch (RuntimeException error) {
                main.post(() -> importFailed(token, R.string.xml_failed));
            }
        });
    }

    void resumePicker() {
        if (xmlSource != null && state == State.OPEN && !loading && !fileBusy) {
            Uri source = xmlSource;
            xmlSource = null;
            readXml(source);
            return;
        }
        if (!returned || state != State.OPEN || loading || fileBusy) return;
        String cardId = pendingCard;
        String fileId = pendingExport;
        Uri uri = destination;
        cancelPicker();
        transfer(cardId, fileId, uri, false);
    }

    void removeFile(Attachment item) {
        transfer(item.cardId, item.id, null, true);
    }

    private void transfer(String cardId, String fileId, Uri uri, boolean remove) {
        if (state != State.OPEN || fileBusy) return;
        int token = ++generation;
        fileBusy = true;
        fileMessage = R.string.file_working;
        update(State.OPEN);
        worker.execute(() -> {
            try {
                Card card = session.card(cardId);
                if (card == null || token != generation) throw new IOException("Missing card");
                int result = R.string.blank;
                try {
                    if (remove) session.removeAttachment(cardId, fileId);
                    else if (uri != null) {
                        AttachmentIO.transfer(getContentResolver(), session, cardId, fileId, uri,
                                () -> token != generation);
                        result = fileId == null ? R.string.file_added : R.string.file_exported;
                    }
                } catch (IOException | RuntimeException e) {
                    result = R.string.file_error;
                }
                List<Attachment> files = session.attachments(cardId);
                List<CardField> values = session.fields(cardId);
                int status = result;
                main.post(() -> {
                    if (token != generation) return;
                    fileBusy = false;
                    fileMessage = status;
                    focusAttachments = selected == null;
                    selected = card;
                    fields = values;
                    attachments = files;
                    update(State.OPEN);
                });
            } catch (IOException | RuntimeException e) {
                main.post(() -> {
                    if (token != generation) return;
                    fileBusy = false;
                    message = fileMessage = R.string.file_error;
                    update(State.OPEN);
                });
            }
        });
    }

    void preview(Attachment item, Consumer<Bitmap> display) {
        if (state != State.OPEN || fileBusy) return;
        int token = ++generation;
        fileBusy = true;
        fileMessage = R.string.file_working;
        update(State.OPEN);
        worker.execute(() -> {
            Bitmap decoded = null;
            try {
                decoded = AttachmentIO.preview(session, item, () -> token != generation);
            } catch (IOException | RuntimeException ignored) {
                // A provider can advertise an image type for an unsupported or damaged file.
            }
            Bitmap image = decoded;
            main.post(() -> {
                if (token != generation) {
                    if (image != null) image.recycle();
                    return;
                }
                fileBusy = false;
                fileMessage = image == null ? R.string.preview_error : R.string.blank;
                update(State.OPEN);
                if (image != null) display.accept(image);
            });
        });
    }

    void closeCard() {
        attachments = Collections.emptyList();
        focusAttachments = false;
        fileBusy = false;
        fileMessage = R.string.blank;
        choosingTemplate = false;
        selected = null;
        fields = Collections.emptyList();
        editing = false;
    }

    void openCard(Card card, boolean edit) {
        if (state != State.OPEN || loading || fileBusy) return;
        int token = ++request;
        loading = true;
        message = R.string.blank;
        update(State.OPEN);
        worker.execute(() -> {
            try {
                List<CardField> values = session.fields(card.id);
                List<Attachment> files = session.attachments(card.id);
                main.post(() -> {
                    if (token != request) return;
                    selected = card;
                    attachments = files;
                    fields = values;
                    editing = edit;
                    loading = false;
                    update(State.OPEN);
                });
            } catch (RuntimeException e) {
                main.post(() -> {
                    if (token != request) return;
                    loading = false;
                    message = R.string.card_error;
                    update(State.OPEN);
                });
            }
        });
    }
    private int request;

    Folder current() { return path.peek(); }

    String query;
    VaultSearch results;
    private final Runnable runSearch = () -> folders(null);

    void search(String text) {
        if (state != State.OPEN || fileBusy || selected != null || choosingTemplate) return;
        main.removeCallbacks(runSearch);
        request++;
        query = text;
        results = null;
        children = Collections.emptyList();
        cards = Collections.emptyList();
        message = R.string.blank;
        loading = text != null && !text.isBlank();
        if (text == null) folders(null);
        else {
            update(State.OPEN);
            if (loading) main.postDelayed(runSearch, 220);
        }
    }

    void enter(Folder folder) {
        if (state != State.OPEN || loading || fileBusy) {
            android.util.Log.w(NAV, "Folder tap blocked: state=" + state + " loading=" + loading
                    + " fileBusy=" + fileBusy + " request=" + request);
            return;
        }
        android.util.Log.d(NAV, "Folder tap accepted");
        if (results != null) {
            path.clear();
            path.addAll(results.path(folder.id));
            query = null;
            results = null;
        } else path.push(folder);
        children = Collections.emptyList();
        cards = Collections.emptyList();
        folders(null);
    }

    void up() {
        if (state != State.OPEN || fileBusy || path.isEmpty()) return;
        path.pop();
        children = Collections.emptyList();
        cards = Collections.emptyList();
        folders(null);
    }

    void folders(Predicate<VaultSession> change) {
        folders(change, null);
    }

    void folders(Predicate<VaultSession> change, Card openAfterSave) {
        if (state != State.OPEN) return;
        String parent = current() == null ? null : current().id;
        String filter = query;
        int token = ++request;
        android.util.Log.d(NAV, "List requested #" + token);
        loading = true;
        message = R.string.blank;
        update(State.OPEN);
        worker.execute(() -> {
            try {
                boolean success = change == null || change.test(session);
                VaultSearch matches = filter == null ? null : session.search(filter);
                List<Folder> rows = matches == null ? session.children(parent) : matches.folders;
                List<Card> items = matches == null ? session.cards(parent) : matches.cards;
                main.post(() -> {
                    if (token != request) {
                        android.util.Log.d(NAV, "List superseded #" + token);
                        return;
                    }
                    results = matches;
                    children = rows;
                    cards = items;
                    closeCard();
                    loading = false;
                    message = success ? R.string.blank : R.string.not_empty;
                    update(State.OPEN);
                    android.util.Log.d(NAV, "List ready #" + token + " visible=" + !screens.isEmpty());
                    if (openAfterSave != null) {
                        focusAttachments = true;
                        openCard(openAfterSave, false);
                    } else resumePicker();
                });
            } catch (RuntimeException e) {
                android.util.Log.e(NAV, "List failed #" + token + " " + e.getClass().getSimpleName());
                main.post(() -> {
                    if (token != request) {
                        android.util.Log.d(NAV, "List superseded #" + token);
                        return;
                    }
                    loading = false;
                    message = selected == null ? R.string.folder_error : R.string.card_error;
                    update(State.OPEN);
                });
            }
        });
    }
    private BiometricKey binding;
    private volatile int generation;
    boolean enabled;
    int message = R.string.blank;

    private final List<UUID> vaults = new java.util.ArrayList<>();

    private Map<UUID, String> vaultNames = new HashMap<>();

    private void select(UUID vaultId) {
        if (!vaults.contains(vaultId)) vaults.add(vaultId);
        var prefs = getSharedPreferences("security", MODE_PRIVATE);
        var changes = prefs.edit().putString("last_vault", vaultId.toString());
        if (!vaultNames.containsKey(vaultId)) {
            Map<UUID, String> saved = new HashMap<>();
            for (UUID vault : vaults) saved.put(vault, prefs.getString("vault_name_" + vault, null));
            vaultNames = VaultNames.assign(vaults, saved, n -> getString(R.string.vault_label, n));
            vaultNames.forEach((vault, name) -> changes.putString("vault_name_" + vault, name));
        }
        changes.apply();
        id = vaultId;
        binding = new BiometricKey(getNoBackupFilesDir().toPath().resolve("vaults"), id);
        enabled = binding.enabled();
    }
    final ActiveScreens screens = new ActiveScreens();
    private static final String NAV = "SafeNav";
    private State state = State.CHECKING;

    @Override public void onCreate() {
        super.onCreate();
        clipboard = new VaultClipboard(this);
        worker.execute(() -> {
            manager = VaultManager.forApplication(this);
            try {
                State result = inspect();
                main.post(() -> update(result));
            } catch (IOException | SecurityException | IllegalArgumentException e) {
                main.post(() -> update(State.UNAVAILABLE));
            }
        });
    }

    private State inspect() throws IOException {
        Path root = getNoBackupFilesDir().toPath().resolve("vaults");
        Files.createDirectories(root);
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(root)) {
            for (Path dir : entries) {
                if (dir.getFileName().toString().startsWith(".creating-")) continue;
                if (Files.isRegularFile(dir.resolve("vault.meta"))
                        && Files.isRegularFile(dir.resolve("vault.db"))) {
                    vaults.add(UUID.fromString(dir.getFileName().toString()));
                    continue;
                }
                return State.UNAVAILABLE;
            }
        }
        if (vaults.isEmpty()) return State.EMPTY;
        Collections.sort(vaults);
        String last = getSharedPreferences("security", MODE_PRIVATE).getString("last_vault", "");
        select(vaults.stream().filter(v -> v.toString().equals(last)).findFirst().orElse(vaults.get(0)));
        return State.LOCKED;
    }

    boolean canSwitch() {
        return (state == State.LOCKED || state == State.EMPTY || state == State.FAILED)
                && id != null && (state != State.LOCKED || vaults.size() > 1);
    }

    String[] vaultLabels() {
        return vaults.stream().map(vaultNames::get).toArray(String[]::new);
    }

    String vaultName() { return vaultNames.get(id); }

    boolean renameVault(String name) {
        if (state != State.OPEN || !VaultNames.available(vaultNames, id, name)) return false;
        getSharedPreferences("security", MODE_PRIVATE).edit().putString("vault_name_" + id, name).apply();
        vaultNames.put(id, name);
        screens.refresh();
        return true;
    }

    int selectedVault() { return vaults.indexOf(id); }

    void switchVault(int index) {
        if (!canSwitch()) return;
        UUID next = vaults.get(index);
        generation++;
        cancelPicker();
        xmlSource = null;
        message = R.string.blank;
        update(State.CHECKING);
        worker.execute(() -> {
            select(next);
            main.post(() -> update(State.LOCKED));
        });
    }

    boolean canCreateAnother() {
        return state == State.OPEN && !loading && !fileBusy && selected == null
                && !choosingTemplate && previewXml == null;
    }

    void startNewVault() {
        if (!canCreateAnother()) return;
        cancelPicker();
        xmlSource = null;
        lock();
        update(State.EMPTY);
    }

    State state() { return state; }

    private void update(State next) {
        state = next;
        screens.refresh();
    }

    void create(char[] password) {
        if (state != State.EMPTY && state != State.FAILED) {
            Arrays.fill(password, (char) 0);
            return;
        }
        update(State.CREATING);
        worker.execute(() -> {
            try {
                select(manager.create(password));
                main.post(() -> update(State.LOCKED));
            } catch (IOException | GeneralSecurityException | RuntimeException | LinkageError e) {
                main.post(() -> update(State.FAILED));
            }
        });
    }
    void prepare(boolean enroll, Consumer<Cipher> callback) {
        if (state != State.LOCKED) return;
        int token = ++generation;
        worker.execute(() -> {
            try {
                Cipher cipher = binding.prepare(enroll);
                main.post(() -> {
                    if (token == generation) callback.accept(cipher);
                });
            } catch (GeneralSecurityException | IOException | RuntimeException e) {
                main.post(() -> {
                    if (token == generation) callback.accept(null);
                });
            }
        });
    }

    void open(char[] password, Cipher cipher) {
        if (state != State.LOCKED) {
            if (password != null) Arrays.fill(password, (char) 0);
            return;
        }
        int token = ++generation;
        message = R.string.blank;
        update(State.OPENING);
        worker.execute(() -> {
            try {
                session = manager.unlock(id, password, cipher);
                boolean bound = binding.enabled();
                main.post(() -> {
                    enabled = bound;
                    if (token == generation) {
                        state = State.OPEN;
                        folders(null);
                    }
                });
            } catch (IOException | GeneralSecurityException | RuntimeException | LinkageError e) {
                manager.lock();
                main.post(() -> {
                    if (token != generation) return;
                    message = cipher == null ? R.string.open_failed : R.string.bio_failed;
                    update(State.LOCKED);
                });
            }
        });
    }

    void disableBiometrics() {
        if (state != State.OPEN) return;
        BiometricKey target = binding;
        worker.execute(() -> {
            try {
                target.disable();
                main.post(() -> {
                    if (target != binding) return;
                    enabled = false;
                    message = R.string.blank;
                    update(state);
                });
            } catch (IOException | GeneralSecurityException | RuntimeException e) {
                main.post(() -> {
                    if (target != binding) return;
                    message = R.string.disable_failed;
                    update(state);
                });
            }
        });
    }

    private final AutoLock autoLock = new AutoLock();
    private final Runnable timeout = () -> {
        if (autoLock.expired(SystemClock.elapsedRealtime())) lock();
    };
    int firstRow;
    int rowOffset;

    int delayIndex() {
        return AutoLock.indexOf(getSharedPreferences("security", MODE_PRIVATE)
                .getInt("background_seconds", 0));
    }

    void setDelay(int index) {
        if (state != State.OPEN) return;
        getSharedPreferences("security", MODE_PRIVATE).edit()
                .putInt("background_seconds", AutoLock.secondsAt(index)).apply();
    }

    // Keep this in the process so recreating the Activity cannot reopen a cancelled prompt.
    private boolean firstScreenPending = true;

    boolean takeBiometricRequest() {
        if (!firstScreenPending || state == State.CHECKING) return false;
        firstScreenPending = false;
        return state == State.LOCKED && enabled;
    }

    void background() {
        firstScreenPending = true;
        if (state != State.OPEN) {
            lock(); // Never finish a pending unlock while the application is hidden.
            return;
        }
        long delay = autoLock.start(SystemClock.elapsedRealtime(), AutoLock.secondsAt(delayIndex()));
        if (delay == 0) lock();
        else main.postDelayed(timeout, delay);
    }

    void foreground() {
        // A sleeping or suspended process can miss the scheduled callback.
        if (autoLock.expired(SystemClock.elapsedRealtime())) lock();
        else cancelTimeout();
    }

    private void cancelTimeout() {
        main.removeCallbacks(timeout);
        autoLock.cancel();
    }

    void lock() {
        cancelTimeout();
        firstRow = rowOffset = 0;
        generation++;
        if (state == State.OPEN || state == State.OPENING) {
            request++;
            loading = false;
            children = Collections.emptyList();
            cards = Collections.emptyList();
            closeCard();
            path.clear();
            previewXml = null;
            main.removeCallbacks(runSearch);
            query = null;
            results = null;
            worker.execute(() -> {
                manager.lock();
                session = null;
            });
            message = R.string.blank;
            update(State.LOCKED);
        }
    }
}
