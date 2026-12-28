package ru.easty.androidx.safepp.vault;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import ru.easty.androidx.safepp.crypto.VaultKeys;

/** SPPB v1: header, source UUID, wrapped key, encrypted DB, HMAC. No device keys. */
final class VaultBackup {
    private static final int MAGIC = 0x53505042;
    private static final int FORMAT = 1;

    private static Mac authenticator(byte[] key) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        byte[] derived = mac.doFinal("SafePlusPlus backup v1".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        try {
            mac.init(new SecretKeySpec(derived, "HmacSHA256"));
            return mac;
        } finally {
            Arrays.fill(derived, (byte) 0);
        }
    }

    private static byte[] header(UUID id, byte[] meta, long size) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(MAGIC);
        out.writeInt(FORMAT);
        out.writeLong(id.getMostSignificantBits());
        out.writeLong(id.getLeastSignificantBits());
        out.writeInt(meta.length);
        out.write(meta);
        out.writeLong(size);
        return bytes.toByteArray();
    }

    private static void copy(InputStream in, OutputStream out, long remaining, Mac mac) throws IOException {
        byte[] buffer = new byte[65536];
        while (remaining > 0) {
            int n = in.read(buffer, 0, (int) Math.min(remaining, buffer.length));
            if (n <= 0) throw new EOFException();
            mac.update(buffer, 0, n);
            out.write(buffer, 0, n);
            remaining -= n;
        }
    }

    static void write(Path dir, UUID id, byte[] key, OutputStream out)
            throws IOException, GeneralSecurityException {
        Path db = dir.resolve("vault.db");
        long size = Files.size(db);
        byte[] header = header(id, Files.readAllBytes(dir.resolve("vault.meta")), size);
        Mac mac = authenticator(key);
        mac.update(header);
        out.write(header);
        try (InputStream source = Files.newInputStream(db)) {
            copy(source, out, size, mac);
            if (source.read() != -1) throw new IOException("Snapshot changed");
        }
        out.write(mac.doFinal());
        out.flush();
    }

    static byte[] read(Path stage, char[] password, InputStream input)
            throws IOException, GeneralSecurityException {
        DataInputStream in = new DataInputStream(new BufferedInputStream(input));
        if (in.readInt() != MAGIC || in.readInt() != FORMAT) throw new IOException("Unsupported backup");
        UUID id = new UUID(in.readLong(), in.readLong());
        int count = in.readInt();
        if (count < 1 || count > 4096) throw new IOException("Invalid metadata length");
        byte[] meta = new byte[count];
        in.readFully(meta);
        long size = in.readLong();
        if (size <= 0 || size > stage.toFile().getUsableSpace()) throw new IOException("Invalid size or no space");
        Files.write(stage.resolve("vault.meta"), meta, StandardOpenOption.CREATE_NEW);
        byte[] key = VaultKeys.unlock(stage, id, password);
        try {
            Mac mac = authenticator(key);
            mac.update(header(id, meta, size));
            try (OutputStream out = Files.newOutputStream(stage.resolve("vault.db"), StandardOpenOption.CREATE_NEW)) {
                copy(in, out, size, mac);
            }
            byte[] tag = new byte[mac.getMacLength()];
            in.readFully(tag);
            if (!MessageDigest.isEqual(mac.doFinal(), tag) || in.read() != -1)
                throw new IOException("Invalid backup");
            return key;
        } catch (IOException | GeneralSecurityException | RuntimeException | Error failure) {
            Arrays.fill(key, (byte) 0);
            throw failure;
        }
    }
}
