package ru.easty.androidx.safepp.database;

import android.content.Context;

import androidx.annotation.WorkerThread;
import androidx.room.Room;

import net.zetetic.database.sqlcipher.SupportOpenHelperFactory;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.UUID;

/** One open vault. The caller owns the original DEK and must clear it after use. */
public final class DatabaseManager implements VaultStore {
    private final VaultDatabase database;
    private final byte[] keySpec;

    private DatabaseManager(VaultDatabase database, byte[] keySpec) {
        this.database = database;
        this.keySpec = keySpec;
    }

    static File databaseFile(Context context, UUID id) {
        return new File(context.getNoBackupFilesDir(), "vaults/" + id + "/vault.db");
    }

    @WorkerThread
    public static DatabaseManager create(Context context, UUID id, byte[] dek) throws IOException {
        return createInDirectory(context, databaseFile(context, id).getParentFile(), dek);
    }

    @WorkerThread
    public static DatabaseManager createInDirectory(Context context, File directory, byte[] dek)
            throws IOException {
        validateKey(dek);
        File file = new File(directory, "vault.db");
        File dir = file.getParentFile();
        if (!dir.mkdirs() && !dir.isDirectory()) {
            throw new IOException("Cannot create vault directory");
        }
        if (!file.createNewFile()) {
            throw new IOException("Vault database already exists");
        }
        try {
            return connect(context, file, dek);
        } catch (RuntimeException | Error failure) {
            if (file.length() == 0 && !file.delete()) {
                failure.addSuppressed(new IOException("Cannot remove empty database"));
            }
            throw failure;
        }
    }

    @WorkerThread
    public static DatabaseManager open(Context context, UUID id, byte[] dek) throws IOException {
        validateKey(dek);
        File file = databaseFile(context, id);
        if (!file.isFile() || file.length() == 0) {
            throw new IOException("Missing or empty vault database");
        }
        return connect(context, file, dek);
    }

    /** Opening through the regular Room builder also upgrades older staged databases. */
    public static void prepareSnapshot(Context context, File directory, byte[] key) throws IOException {
        File file = new File(directory, "vault.db");
        if (!file.isFile() || file.length() == 0) throw new IOException("Missing database");
        try (DatabaseManager manager = connect(context, file, key)) {
            var db = manager.database.getOpenHelper().getWritableDatabase();
            try (var check = db.query("PRAGMA integrity_check")) {
                if (!check.moveToFirst() || !"ok".equals(check.getString(0))) throw new IOException("Integrity");
            }
            try (var check = db.query("PRAGMA foreign_key_check")) {
                if (check.moveToFirst()) throw new IOException("Foreign key");
            }
            try (var checkpoint = db.query("PRAGMA wal_checkpoint(TRUNCATE)")) {
                if (!checkpoint.moveToFirst() || checkpoint.getInt(0) != 0) throw new IOException("Busy");
            }
        }
        if (new File(directory, "vault.db-wal").length() != 0) throw new IOException("Pending WAL");
    }

    private static void validateKey(byte[] dek) {
        if (dek == null || dek.length != 32) {
            throw new IllegalArgumentException("Expected a 256-bit database key");
        }
    }

    // SQLCipher raw key syntax x'<64 hex digits>'. Never convert the key to a String.
    static byte[] encodeKey(byte[] dek) {
        validateKey(dek);
        String digits = "0123456789abcdef";
        byte[] spec = new byte[67];
        spec[0] = 'x';
        spec[1] = 39;
        int offset = 2;
        for (byte b : dek) {
            spec[offset++] = (byte) digits.charAt((b & 255) >>> 4);
            spec[offset++] = (byte) digits.charAt(b & 15);
        }
        spec[offset] = 39;
        return spec;
    }

    private static DatabaseManager connect(Context context, File file, byte[] dek) {
        System.loadLibrary("sqlcipher");
        byte[] spec = encodeKey(dek);
        VaultDatabase db = null;
        try {
            db = Room.databaseBuilder(context.getApplicationContext(), VaultDatabase.class,
                            file.getAbsolutePath())
                    .openHelperFactory(new SupportOpenHelperFactory(spec))
                    .build();
            // Room opens lazily. Read the encrypted schema before returning a session.
            db.getOpenHelper().getWritableDatabase().getVersion();
            return new DatabaseManager(db, spec);
        } catch (RuntimeException | Error failure) {
            Arrays.fill(spec, (byte) 0);
            if (db != null) {
                db.close();
            }
            throw failure;
        }
    }

    @Override
    public AttachmentDao attachments() {
        return database.attachments();
    }

    @Override
    public SearchDao search() {
        return database.search();
    }

    @Override
    public CardDao cards() {
        return database.cards();
    }

    @Override
    public FolderDao folders() {
        return database.folders();
    }

    public SettingsDao settings() {
        return database.settings();
    }

    @Override
    public void close() {
        try {
            database.close();
        } finally {
            Arrays.fill(keySpec, (byte) 0);
        }
    }
}
