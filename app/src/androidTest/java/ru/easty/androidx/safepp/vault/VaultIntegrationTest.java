package ru.easty.androidx.safepp.vault;

import android.content.Context;
import androidx.test.core.app.ApplicationProvider;
import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.List;
import ru.easty.androidx.safepp.database.Card;
import ru.easty.androidx.safepp.database.CardField;
import javax.crypto.AEADBadTagException;
import static org.junit.Assert.*;

public class VaultIntegrationTest {
    @Test public void restoreEncryptedVersionOne() throws Exception {
        Context app = ApplicationProvider.getApplicationContext();
        Path source = Files.createTempDirectory(app.getCacheDir().toPath(), "legacy");
        UUID restored = null;
        UUID original = UUID.randomUUID();
        try (VaultManager manager = VaultManager.forApplication(app)) {
            byte[] key = ru.easty.androidx.safepp.crypto.VaultKeys.create(source, original, "test".toCharArray());
            var backup = new java.io.ByteArrayOutputStream();
            try {
                ru.easty.androidx.safepp.database.LegacyDatabase.create(app, source, key);
                VaultBackup.write(source, original, key, backup);
            } finally {
                java.util.Arrays.fill(key, (byte) 0);
            }
            restored = manager.restore("test".toCharArray(), new java.io.ByteArrayInputStream(backup.toByteArray()));
            assertNotEquals(original, restored);
            try (VaultSession session = manager.unlock(restored, "test".toCharArray())) {
                assertEquals("from-v1", session.getSetting("marker"));
                session.createFolder(null, "New folder", "bank");
                assertEquals("bank", session.children(null).get(0).icon);
            }
        } finally {
            cleanFixture(source);
            if (restored != null) cleanFixture(app.getNoBackupFilesDir().toPath()
                    .resolve("vaults").resolve(restored.toString()));
        }
    }

    private static void cleanFixture(Path directory) throws Exception {
        android.database.sqlite.SQLiteDatabase.deleteDatabase(directory.resolve("vault.db").toFile());
        Files.deleteIfExists(directory.resolve("vault.meta"));
        Files.deleteIfExists(directory);
    }

    @Test public void reopenEncryptedSettings() throws Exception {
        Context app = ApplicationProvider.getApplicationContext();
        UUID id = null;
        try (VaultManager manager = VaultManager.forApplication(app)) {
            id = manager.create("test".toCharArray());
            UUID created = id;
            VaultSession first = manager.unlock(id, "test".toCharArray());
            first.putSetting("example", "saved");
            var parent = first.createFolder(null, " Папка ", "bank");
            var child = first.createFolder(parent.id, "Nested");
            first.editFolder(child.id, "Документы", "passport");
            assertFalse(first.deleteEmptyFolder(parent.id));
            assertThrows(IllegalArgumentException.class, () -> first.createFolder(null, "  "));
            Card card = new Card(UUID.randomUUID().toString(), child.id, "Почта", "LOGIN");
            first.saveCard(card, List.of(
                    new CardField(card.id, 0, "Логин", "user", false),
                    new CardField(card.id, 1, "Пароль", " тест 🔐 ", true)));
            assertFalse(first.deleteEmptyFolder(child.id));
            byte[] attachment = new byte[600001];
            new java.util.Random(42).nextBytes(attachment);
            first.attach(card.id, "Файл.bin", "application/octet-stream",
                    new java.io.ByteArrayInputStream(attachment), () -> false);
            assertThrows(java.io.UncheckedIOException.class, () -> first.attach(card.id, "cancel", "text/plain",
                    new java.io.ByteArrayInputStream(attachment), () -> true));
            manager.lock();
            assertThrows(IllegalStateException.class, () -> first.attachments(card.id));
            assertThrows(IllegalStateException.class, () -> first.search("Почта"));
            assertThrows(IllegalStateException.class, () -> first.fields(card.id));
            assertThrows(IllegalStateException.class, () -> first.children(null));
            assertThrows(IllegalStateException.class, () -> first.getSetting("example"));
            assertThrows(AEADBadTagException.class, () -> manager.unlock(created, "bad".toCharArray()));
            try (VaultSession second = manager.unlock(id, "test".toCharArray())) {
                assertEquals("Папка", second.children(null).get(0).name);
                assertEquals("Документы", second.children(parent.id).get(0).name);
                assertEquals("bank", second.children(null).get(0).icon);
                assertEquals("passport", second.search("докум").folders.get(0).icon);
                second.editFolder(child.id, "Документы", null);
                assertEquals(null, second.children(parent.id).get(0).icon);
                assertEquals(child.id, second.search("докум").folders.get(0).id);
                assertEquals(card.id, second.search("ПОЧТА").cards.get(0).id);
                assertEquals(card.id, second.search("USER").cards.get(0).id);
                assertTrue(second.search("тест").cards.isEmpty());
                assertTrue(second.cards(null).isEmpty());
                assertEquals("Почта", second.cards(child.id).get(0).title);
                assertTrue(second.fields(card.id).get(1).secret);
                assertEquals(" тест 🔐 ", second.fields(card.id).get(1).value);
                second.saveCard(card, List.of(new CardField(card.id, 0, "Поле", "42", true)));
                assertEquals(1, second.fields(card.id).size());
                assertEquals(1, second.attachments(card.id).size());
                var file = second.attachments(card.id).get(0);
                assertEquals("Файл.bin", file.name);
                assertEquals(attachment.length, file.size);
                var output = new java.io.ByteArrayOutputStream();
                second.export(card.id, file.id, output, () -> false);
                assertArrayEquals(attachment, output.toByteArray());
                assertTrue(second.deleteCard(card.id));
                assertTrue(second.attachments(card.id).isEmpty());
                assertTrue(second.fields(card.id).isEmpty());
                assertTrue(second.deleteEmptyFolder(child.id));
                assertTrue(second.deleteEmptyFolder(parent.id));
                assertTrue(second.children(null).isEmpty());
                String xml = "<export><folder title='Test'><description>Folder info</description>"
                        + "<card title='Mail'><field title='Password' hidden='true'>test</field>"
                        + "<field title='Date' type='date'>2000-02-29</field>"
                        + "<field title='Code' type='number'>0012</field>"
                        + "</card></folder></export>";
                var batch = ru.easty.androidx.safepp.importer.SafeBoxXml.read(
                        new java.io.ByteArrayInputStream(xml.getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                        "Import", "Description");
                var calls = new java.util.concurrent.atomic.AtomicInteger();
                assertThrows(java.util.concurrent.CancellationException.class,
                        () -> second.importXml(batch, () -> calls.incrementAndGet() > 1));
                assertTrue(second.children(null).isEmpty());
                second.importXml(batch, () -> false);
                var importedFolder = second.children(batch.folders.get(0).id).get(0);
                assertEquals("Folder info", importedFolder.description);
                var importedCard = second.cards(importedFolder.id).get(0);
                var values = second.fields(importedCard.id);
                assertTrue(values.get(0).secret);
                assertEquals(ru.easty.androidx.safepp.database.FieldType.DATE, values.get(1).type);
                assertEquals("2000-02-29", values.get(1).value);
                assertEquals(ru.easty.androidx.safepp.database.FieldType.NUMBER, values.get(2).type);
                assertEquals("0012", values.get(2).value);
                assertEquals("saved", second.getSetting("example"));
            }
        } finally {
            if (id != null) {
                Path dir = app.getNoBackupFilesDir().toPath().resolve("vaults").resolve(id.toString());
                android.database.sqlite.SQLiteDatabase.deleteDatabase(dir.resolve("vault.db").toFile());
                Files.delete(dir.resolve("vault.meta"));
                Files.delete(dir);
            }
        }
    }
}
