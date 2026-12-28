package ru.easty.androidx.safepp.vault;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.spec.GCMParameterSpec;

import ru.easty.androidx.safepp.database.SettingsDao;
import ru.easty.androidx.safepp.database.VaultStore;
import static org.junit.Assert.*;

public class VaultManagerTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    private static class Stores implements VaultManager.Stores {
        byte[] retained;
        byte[] original;
        int closes;
        boolean rejectMigration;

        public void prepareSnapshot(Path directory, byte[] key) throws IOException {
            assertArrayEquals(original, key);
            if (rejectMigration) throw new IOException("Migration failed");
        }

        public void initialize(Path dir, byte[] key) throws IOException {
            retained = key;
            original = key.clone();
            Files.write(dir.resolve("vault.db"), new byte[]{1});
        }

        public VaultStore open(UUID id, byte[] key) {
            assertArrayEquals(original, key);
            retained = key;
            return new VaultStore() {
                public ru.easty.androidx.safepp.database.CardDao cards() { throw new AssertionError(); }
                public ru.easty.androidx.safepp.database.FolderDao folders() { throw new AssertionError(); }
                public ru.easty.androidx.safepp.database.SearchDao search() { throw new AssertionError(); }
                public ru.easty.androidx.safepp.database.AttachmentDao attachments() { throw new AssertionError(); }
                public SettingsDao settings() { throw new AssertionError("Unexpected DAO access"); }
                public void close() { closes++; }
            };
        }
    }

    @Test public void creatingSecondVaultKeepsFirstAccessible() throws Exception {
        Stores stores = new Stores();
        try (VaultManager manager = new VaultManager(temp.getRoot().toPath(), stores)) {
            UUID first = manager.create("first".toCharArray());
            byte[] firstKey = stores.original;
            UUID second = manager.create("second".toCharArray());
            assertNotEquals(first, second);
            assertEquals(second, manager.unlock(second, "second".toCharArray()).id());
            manager.lock();
            stores.original = firstKey;
            assertEquals(first, manager.unlock(first, "first".toCharArray()).id());
        }
    }

    @Test public void portableBackupRestoresWithoutReplacingSource() throws Exception {
        Stores stores = new Stores();
        Path root = temp.getRoot().toPath();
        try (VaultManager manager = new VaultManager(root, stores)) {
            UUID id = manager.create("test".toCharArray());
            Path source = root.resolve(id.toString());
            byte[] data = new byte[150000];
            new java.util.Random(1).nextBytes(data);
            Files.write(source.resolve("vault.db"), data);
            Files.writeString(source.resolve("device-only"), "private");
            var buffer = new java.io.ByteArrayOutputStream();
            char[] password = "test".toCharArray();
            manager.backup(id, password, buffer);
            assertArrayEquals(new char[4], password);
            byte[] archive = buffer.toByteArray();
            assertThrows(AEADBadTagException.class, () -> manager.restore("bad".toCharArray(),
                    new java.io.ByteArrayInputStream(archive)));
            byte[] modified = archive.clone();
            modified[70000] ^= 1;
            for (byte[] bad : new byte[][]{modified, java.util.Arrays.copyOf(archive, archive.length - 1),
                    java.util.Arrays.copyOf(archive, archive.length + 1), new byte[0]}) {
                assertThrows(IOException.class, () -> manager.restore("test".toCharArray(),
                        new java.io.ByteArrayInputStream(bad)));
            }
            stores.rejectMigration = true;
            assertThrows(IOException.class, () -> manager.restore("test".toCharArray(),
                    new java.io.ByteArrayInputStream(archive)));
            try (var files = Files.list(root)) { assertEquals(1, files.count()); }
            stores.rejectMigration = false;
            UUID restored = manager.restore("test".toCharArray(), new java.io.ByteArrayInputStream(archive));
            assertNotEquals(id, restored);
            Path copy = root.resolve(restored.toString());
            assertFalse(Files.exists(copy.resolve("device-only")));
            assertArrayEquals(data, Files.readAllBytes(copy.resolve("vault.db")));
            assertArrayEquals(data, Files.readAllBytes(source.resolve("vault.db")));
            assertEquals(restored, manager.unlock(restored, "test".toCharArray()).id());
            manager.lock();
            assertEquals(id, manager.unlock(id, "test".toCharArray()).id());
        }
    }

    @Test public void keysAndSessionsHaveLimitedLifetime() throws Exception {
        Stores stores = new Stores();
        Path root = temp.getRoot().toPath();
        try (VaultManager manager = new VaultManager(root, stores)) {
            char[] password = "test".toCharArray();
            UUID id = manager.create(password);
            assertArrayEquals(new char[4], password);
            assertArrayEquals(new byte[32], stores.retained);
            assertTrue(Files.exists(root.resolve(id.toString()).resolve("vault.meta")));
            char[] bad = "wrong".toCharArray();
            assertThrows(AEADBadTagException.class, () -> manager.unlock(id, bad));
            assertArrayEquals(new char[5], bad);
            VaultSession session = manager.unlock(id, "test".toCharArray());
            assertArrayEquals(new byte[32], stores.retained);
            assertFalse(session.isLocked());
            assertThrows(IllegalStateException.class, () -> manager.unlock(id, "test".toCharArray()));
            manager.lock();
            session.close();
            assertEquals(1, stores.closes);
            assertTrue(session.isLocked());
            assertThrows(IllegalStateException.class, () -> session.children(null));
            assertThrows(IllegalStateException.class, () -> session.createFolder(null, "test"));
            assertThrows(IllegalStateException.class, () -> session.renameFolder("id", "test"));
            assertThrows(IllegalStateException.class, () -> session.deleteEmptyFolder("id"));
            assertThrows(IllegalStateException.class, () -> session.getSetting("name"));
            assertThrows(IllegalStateException.class, () -> session.putSetting("name", "a"));
            assertEquals(id, manager.unlock(id, "test".toCharArray()).id());
        }
        assertEquals(2, stores.closes);
    }

    @Test public void failedCreationLeavesExistingFilesAlone() throws Exception {
        Path root = temp.getRoot().toPath();
        Path existing = Files.createFile(root.resolve("existing"));
        Stores stores = new Stores() {
            @Override public void initialize(Path dir, byte[] key) throws IOException {
                super.initialize(dir, key);
                throw new IOException("Simulated storage failure");
            }
        };
        char[] password = "test".toCharArray();
        VaultManager manager = new VaultManager(root, stores);
        assertThrows(IOException.class, () -> manager.create(password));
        assertArrayEquals(new char[4], password);
        assertArrayEquals(new byte[32], stores.retained);
        assertTrue(Files.exists(existing));
        try (var entries = Files.list(root)) {
            assertEquals(1, entries.count());
        }
    }

    @Test public void biometricBindingRequiresPasswordAndAuthenticatedKey() throws Exception {
        Path root = temp.getRoot().toPath();
        Stores stores = new Stores();
        try (VaultManager manager = new VaultManager(root, stores)) {
            UUID id = manager.create("test".toCharArray());
            BiometricKey binding = new BiometricKey(root, id);
            KeyGenerator generator = KeyGenerator.getInstance("AES");
            generator.init(256);
            var deviceKey = generator.generateKey();
            Cipher wrap = Cipher.getInstance("AES/GCM/NoPadding");
            wrap.init(Cipher.ENCRYPT_MODE, deviceKey);
            assertThrows(AEADBadTagException.class,
                    () -> manager.unlock(id, "bad".toCharArray(), wrap));
            assertFalse(binding.enabled());
            manager.unlock(id, "test".toCharArray(), wrap).close();
            assertTrue(binding.enabled());
            Cipher unwrap = Cipher.getInstance("AES/GCM/NoPadding");
            GCMParameterSpec spec = new GCMParameterSpec(128, wrap.getIV());
            unwrap.init(Cipher.DECRYPT_MODE, generator.generateKey(), spec);
            assertThrows(AEADBadTagException.class, () -> manager.unlock(id, null, unwrap));
            unwrap.init(Cipher.DECRYPT_MODE, deviceKey, spec);
            assertEquals(id, manager.unlock(id, null, unwrap).id());
            assertArrayEquals(new byte[32], stores.retained);
        }
    }
}
