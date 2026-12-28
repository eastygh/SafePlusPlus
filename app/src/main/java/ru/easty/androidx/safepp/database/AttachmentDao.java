package ru.easty.androidx.safepp.database;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;
import androidx.room.Transaction;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;

@Dao
public abstract class AttachmentDao {
    private static final int PART_SIZE = 256 * 1024;

    @Query("SELECT * FROM attachments WHERE card_id = :cardId ORDER BY name COLLATE NOCASE, id")
    public abstract List<Attachment> list(String cardId);

    @Query("SELECT * FROM attachments WHERE card_id = :cardId AND id = :id")
    public abstract Attachment get(String cardId, String id);

    @Query("DELETE FROM attachments WHERE card_id = :cardId AND id = :id")
    public abstract int remove(String cardId, String id);

    @Insert protected abstract void insert(Attachment item);
    @Insert protected abstract void insertPart(AttachmentPart part);
    @Query("UPDATE attachments SET size = :size WHERE id = :id")
    protected abstract void finish(String id, long size);

    @Query("SELECT data FROM attachment_parts WHERE attachment_id = :id AND position = :position")
    protected abstract byte[] part(String id, int position);

    // Keep individual blobs below CursorWindow limits. Any read failure rolls back the entire import.
    @Transaction
    public void add(String cardId, String name, String mime, InputStream input, BooleanSupplier cancelled) {
        String id = UUID.randomUUID().toString();
        insert(new Attachment(id, cardId, name, mime, 0));
        long size = 0;
        byte[] buffer = new byte[PART_SIZE];
        try {
            for (int position = 0; ; position++) {
                if (cancelled.getAsBoolean()) throw new IOException("Cancelled");
                int n = input.readNBytes(buffer, 0, buffer.length);
                if (cancelled.getAsBoolean()) throw new IOException("Cancelled");
                if (n == 0) break;
                byte[] bytes = n == buffer.length ? buffer : Arrays.copyOf(buffer, n);
                try {
                    insertPart(new AttachmentPart(id, position, bytes));
                } finally {
                    if (bytes != buffer) Arrays.fill(bytes, (byte) 0);
                }
                size += n;
            }
            finish(id, size);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            Arrays.fill(buffer, (byte) 0);
        }
    }

    public void write(Attachment item, OutputStream output, BooleanSupplier cancelled) throws IOException {
        long remaining = item.size;
        for (int position = 0; remaining > 0; position++) {
            if (cancelled.getAsBoolean()) throw new IOException("Cancelled");
            byte[] data = part(item.id, position);
            if (data == null) throw new IOException("Missing attachment part");
            try {
                if (data.length != Math.min(PART_SIZE, remaining)) throw new IOException("Invalid part");
                output.write(data);
                remaining -= data.length;
            } finally {
                Arrays.fill(data, (byte) 0);
            }
        }
    }
}
