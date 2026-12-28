package ru.easty.androidx.safepp.vault;

import android.content.Context;
import javax.crypto.Cipher;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.UUID;

import ru.easty.androidx.safepp.crypto.VaultKeys;
import ru.easty.androidx.safepp.database.DatabaseManager;
import ru.easty.androidx.safepp.database.VaultStore;

/** Share one manager per application. Run blocking operations on a worker thread. */
public final class VaultManager implements AutoCloseable {
    interface Stores {
        void initialize(Path directory, byte[] key) throws IOException;
        VaultStore open(UUID id, byte[] key) throws IOException;
        void prepareSnapshot(Path directory, byte[] key) throws IOException;
    }

    private final Path root;
    private final Stores stores;
    private VaultSession active;

    public static VaultManager forApplication(Context context) {
        Context app = context.getApplicationContext();
        return new VaultManager(app.getNoBackupFilesDir().toPath().resolve("vaults"), new Stores() {
            @Override
            public void initialize(Path directory, byte[] key) throws IOException {
                try (DatabaseManager db = DatabaseManager.createInDirectory(app, directory.toFile(), key)) {
                    db.settings().get("schema_check");
                }
            }

            @Override
            public void prepareSnapshot(Path directory, byte[] key) throws IOException {
                DatabaseManager.prepareSnapshot(app, directory.toFile(), key);
            }

            @Override
            public VaultStore open(UUID id, byte[] key) throws IOException {
                return DatabaseManager.open(app, id, key);
            }
        });
    }

    VaultManager(Path root, Stores stores) {
        this.root = root;
        this.stores = stores;
    }

    /** Creates a closed vault. Both create and unlock consume and clear the password. */
    public synchronized UUID create(char[] password) throws IOException, GeneralSecurityException {
        byte[] key = null;
        try {
            UUID id = UUID.randomUUID();
            Files.createDirectories(root);
            Path stage = Files.createTempDirectory(root, ".creating-");
            try {
                key = VaultKeys.create(stage, id, password);
                stores.initialize(stage, key);
                if (Files.size(stage.resolve("vault.db")) == 0) {
                    throw new IOException("Empty vault database");
                }
                Files.move(stage, root.resolve(id.toString()), StandardCopyOption.ATOMIC_MOVE);
                return id;
            } catch (IOException | GeneralSecurityException | RuntimeException | Error failure) {
                try {
                    discardStage(stage);
                } catch (IOException cleanup) {
                    failure.addSuppressed(cleanup);
                }
                throw failure;
            }
        } finally {
            clear(password, key);
        }
    }

    public synchronized VaultSession unlock(UUID id, char[] password)
            throws IOException, GeneralSecurityException {
        return unlock(id, password, null);
    }

    public synchronized VaultSession unlock(UUID id, char[] password, Cipher authenticated)
            throws IOException, GeneralSecurityException {
        byte[] key = null;
        try {
            if (active != null && !active.isLocked()) {
                throw new IllegalStateException("Lock the current vault first");
            }
            BiometricKey binding = new BiometricKey(root, id);
            key = password == null ? binding.unwrap(java.util.Objects.requireNonNull(authenticated))
                    : VaultKeys.unlock(root.resolve(id.toString()), id, password);
            VaultStore store = stores.open(id, key);
            try {
                if (authenticated != null && password != null) binding.bind(authenticated, key);
                active = new VaultSession(id, store);
            } catch (IOException | GeneralSecurityException | RuntimeException | Error failure) {
                store.close();
                throw failure;
            }
            return active;
        } finally {
            clear(password, key);
        }
    }

    public synchronized void backup(UUID id, char[] password, java.io.OutputStream output)
            throws IOException, GeneralSecurityException {
        byte[] key = null;
        try {
            if (active != null) throw new IllegalStateException("Lock first");
            Path dir = root.resolve(id.toString());
            key = VaultKeys.unlock(dir, id, password);
            stores.prepareSnapshot(dir, key);
            VaultBackup.write(dir, id, key, output);
        } finally {
            clear(password, key);
        }
    }

    public synchronized UUID restore(char[] password, java.io.InputStream input)
            throws IOException, GeneralSecurityException {
        Path stage = null;
        byte[] key = null;
        try {
            if (active != null) throw new IllegalStateException("Lock first");
            Files.createDirectories(root);
            stage = Files.createTempDirectory(root, ".creating-");
            key = VaultBackup.read(stage, password, input);
            stores.prepareSnapshot(stage, key);
            UUID restored = UUID.randomUUID();
            Files.delete(stage.resolve("vault.meta"));
            VaultKeys.wrap(stage, restored, password, key);
            Files.move(stage, root.resolve(restored.toString()), StandardCopyOption.ATOMIC_MOVE);
            stage = null;
            return restored;
        } finally {
            clear(password, key);
            if (stage != null) discardStage(stage);
        }
    }

    public synchronized void lock() {
        if (active != null) {
            active.close();
            active = null;
        }
    }

    @Override
    public void close() {
        lock();
    }

    private static void clear(char[] password, byte[] key) {
        if (password != null) Arrays.fill(password, (char) 0);
        if (key != null) Arrays.fill(key, (byte) 0);
    }

    private static void discardStage(Path stage) throws IOException {
        try (DirectoryStream<Path> files = Files.newDirectoryStream(stage)) {
            for (Path file : files) Files.delete(file);
        }
        Files.delete(stage);
    }
}
