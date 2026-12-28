package ru.easty.androidx.safepp.database;

import android.content.Context;
import androidx.test.core.app.ApplicationProvider;

import org.junit.After;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.UUID;

import static org.junit.Assert.*;

public class DatabaseManagerTest {
    private final Context context = ApplicationProvider.getApplicationContext();
    private final UUID id = UUID.randomUUID();
    private final File file = DatabaseManager.databaseFile(context, id);
    private final byte[] key = new byte[32];

    @After
    public void cleanup() throws IOException {
        Arrays.fill(key, (byte) 0);
        android.database.sqlite.SQLiteDatabase.deleteDatabase(file);
        Files.deleteIfExists(file.getParentFile().toPath());
    }

    @Test
    public void encryptedRoundTripSurvivesWrongKey() throws IOException {
        new SecureRandom().nextBytes(key);
        String marker = "private-" + UUID.randomUUID();
        try (DatabaseManager db = DatabaseManager.create(context, id, key)) {
            db.settings().put(new VaultSetting("marker", marker));
        }
        String bytes = new String(Files.readAllBytes(file.toPath()), StandardCharsets.ISO_8859_1);
        assertFalse(bytes.isEmpty());
        assertFalse(bytes.startsWith("SQLite format 3"));
        assertFalse(bytes.contains(marker));
        assertThrows(IOException.class, () -> DatabaseManager.create(context, id, key));
        byte[] wrong = new byte[32];
        new SecureRandom().nextBytes(wrong);
        assertThrows(RuntimeException.class, () -> DatabaseManager.open(context, id, wrong).close());
        try (DatabaseManager db = DatabaseManager.open(context, id, key)) {
            assertEquals(marker, db.settings().get("marker"));
        }
    }

    @Test
    public void invalidRequestsDoNotCreateDatabase() {
        assertThrows(IOException.class, () -> DatabaseManager.open(context, id, key));
        assertThrows(IllegalArgumentException.class,
                () -> DatabaseManager.create(context, id, new byte[0]));
        assertFalse(file.exists());
    }
}
