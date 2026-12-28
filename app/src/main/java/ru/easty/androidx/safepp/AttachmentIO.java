package ru.easty.androidx.safepp;

import android.content.ContentResolver;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.provider.OpenableColumns;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.function.BooleanSupplier;

import ru.easty.androidx.safepp.database.Attachment;
import ru.easty.androidx.safepp.vault.VaultSession;

final class AttachmentIO {
    static final int PICK = 104;
    static final int SAVE = 105;
    static final int PREVIEW_LIMIT = 24 * 1024 * 1024;

    private AttachmentIO() {}

    static void transfer(ContentResolver resolver, VaultSession session, String cardId,
                         String exportId, Uri uri, BooleanSupplier cancelled) throws IOException {
        if (!ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())) throw new IOException("Invalid URI");
        if (exportId != null) {
            try (OutputStream out = resolver.openOutputStream(uri, "wt")) {
                if (out == null) throw new IOException("No output");
                session.export(cardId, exportId, out, cancelled);
            }
            return;
        }
        String name = null;
        try (Cursor cursor = resolver.query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) name = cursor.getString(0);
        }
        if (name == null || name.isBlank()) name = "attachment";
        name = name.replaceAll("[/\\\\\\p{Cntrl}]", "_");
        String mime = resolver.getType(uri);
        if (mime == null) mime = "application/octet-stream";
        try (InputStream input = resolver.openInputStream(uri)) {
            if (input == null) throw new IOException("No input");
            session.attach(cardId, name, mime, input, cancelled);
        }
    }

    static Bitmap preview(VaultSession session, Attachment item, BooleanSupplier cancelled)
            throws IOException {
        if (item.size <= 0 || item.size > PREVIEW_LIMIT) throw new IOException("Invalid preview size");
        ByteBuffer data = ByteBuffer.allocate((int) item.size);
        try {
            session.export(item.cardId, item.id, new OutputStream() {
                @Override public void write(int b) { data.put((byte) b); }
                @Override public void write(byte[] b, int off, int len) { data.put(b, off, len); }
            }, cancelled);
            data.flip();
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(data), (decoder, info, source) -> {
                int side = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
                decoder.setTargetSampleSize(Math.max(1, (int) Math.ceil(side / 2048.0)));
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            });
        } finally {
            Arrays.fill(data.array(), (byte) 0);
        }
    }
}
