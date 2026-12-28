package ru.easty.androidx.safepp.database;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;

public class AttachmentDaoTest {
    private static class Parts extends AttachmentDao {
        Attachment item;
        final List<byte[]> chunks = new ArrayList<>();
        boolean finished;

        public List<Attachment> list(String cardId) { return List.of(item); }
        public Attachment get(String cardId, String id) { return item; }
        public int remove(String cardId, String id) { throw new AssertionError(); }
        protected void insert(Attachment value) { item = value; }
        protected void insertPart(AttachmentPart part) {
            assertEquals(chunks.size(), part.position);
            assertEquals(item.id, part.attachmentId);
            assertTrue(part.data.length <= 262144);
            chunks.add(part.data.clone());
        }
        protected void finish(String id, long size) {
            item = new Attachment(id, item.cardId, item.name, item.mime, size);
            finished = true;
        }
        protected byte[] part(String id, int position) { return chunks.get(position); }
    }

    @Test public void roundTripAcrossBoundaries() throws IOException {
        for (int length : new int[]{0, 1, 262143, 262144, 262145, 1048591}) {
            Parts parts = new Parts();
            byte[] original = new byte[length];
            new Random(11).nextBytes(original);
            parts.add("card", "Фото.jpg", "image/jpeg", new ByteArrayInputStream(original), () -> false);
            assertTrue(parts.finished);
            assertEquals(length, parts.item.size);
            ByteArrayOutputStream result = new ByteArrayOutputStream();
            parts.write(parts.item, result, () -> false);
            assertArrayEquals(original, result.toByteArray());
        }
    }

    @Test public void interruptedImportNeverFinishes() {
        Parts parts = new Parts();
        assertThrows(UncheckedIOException.class, () -> parts.add("card", "name", "text/plain",
                new ByteArrayInputStream(new byte[300000]), () -> !parts.chunks.isEmpty()));
        assertFalse(parts.finished);
    }

    @Test public void rejectsTruncatedPartsAndCancelledExports() {
        Parts parts = new Parts();
        parts.add("card", "name", "text/plain", new ByteArrayInputStream(new byte[100]), () -> false);
        assertThrows(IOException.class, () -> parts.write(parts.item, new ByteArrayOutputStream(), () -> true));
        parts.chunks.set(0, new byte[99]);
        assertThrows(IOException.class, () -> parts.write(parts.item, new ByteArrayOutputStream(), () -> false));
    }
}
