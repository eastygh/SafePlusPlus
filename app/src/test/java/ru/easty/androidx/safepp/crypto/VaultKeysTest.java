package ru.easty.androidx.safepp.crypto;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.UUID;
import javax.crypto.AEADBadTagException;

import static org.junit.Assert.*;

public class VaultKeysTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private final UUID id = UUID.randomUUID();
    private final char[] password = "Тест 🔐 123".toCharArray();

    @Test public void roundTripAndNoOverwrite() throws Exception {
        Path dir = temp.newFolder().toPath();
        byte[] key = VaultKeys.create(dir, id, password);
        assertEquals(32, key.length);
        assertThrows(FileAlreadyExistsException.class,
                () -> VaultKeys.create(dir, id, "another".toCharArray()));
        assertThrows(AEADBadTagException.class,
                () -> VaultKeys.unlock(dir, id, "wrong".toCharArray()));
        assertArrayEquals(key, VaultKeys.unlock(dir, id, password));
        assertFalse(Arrays.equals(key, VaultKeys.create(temp.newFolder().toPath(), id, password)));
    }

    @Test public void rejectsTampering() throws Exception {
        Path dir = temp.newFolder().toPath();
        VaultKeys.create(dir, id, password);
        Path file = dir.resolve("vault.meta");
        byte[] data = Files.readAllBytes(file);
        assertEquals(97, data.length);
        assertThrows(IOException.class, () -> VaultKeys.unlock(dir, UUID.randomUUID(), password));
        for (int offset : new int[]{21, 37, 49, 96}) {
            byte[] copy = data.clone();
            copy[offset] ^= 1;
            Files.write(file, copy);
            assertThrows(AEADBadTagException.class, () -> VaultKeys.unlock(dir, id, password));
        }
        for (int length : new int[]{0, 96, 98}) {
            Files.write(file, Arrays.copyOf(data, length));
            assertThrows(IOException.class, () -> VaultKeys.unlock(dir, id, password));
        }
        data[4]++;
        Files.write(file, data);
        assertThrows(IOException.class, () -> VaultKeys.unlock(dir, id, password));
    }

    @Test public void rejectsEmptyPassword() throws Exception {
        Path dir = temp.newFolder().toPath();
        assertThrows(IllegalArgumentException.class, () -> VaultKeys.create(dir, id, new char[0]));
        assertFalse(Files.exists(dir.resolve("vault.meta")));
    }
}
