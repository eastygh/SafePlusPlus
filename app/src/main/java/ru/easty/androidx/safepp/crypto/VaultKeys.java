package ru.easty.androidx.safepp.crypto;

import org.bouncycastle.crypto.PasswordConverter;
import org.bouncycastle.crypto.generators.Argon2BytesGenerator;
import org.bouncycastle.crypto.params.Argon2Parameters;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.UUID;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Blocking operations. Caller clears the password and returned database key in finally.
 * Use a private, per-vault staging directory for creation, then publish the complete vault.
 */
public final class VaultKeys {
    private static final int MAGIC = 0x5350504B; // SPPK
    private static final int VERSION = 1;
    private static final int KEY = 32;
    private static final int SALT = 16;
    private static final int NONCE = 12;
    private static final int TAG = 16;
    private static final int HEADER = 4 + 1 + 16 + SALT + NONCE;
    private static final int SIZE = HEADER + KEY + TAG;
    private static final SecureRandom RANDOM = new SecureRandom();

    private VaultKeys() {}

    public static byte[] create(Path directory, UUID id, char[] password)
            throws IOException, GeneralSecurityException {
        byte[] key = randomBytes(KEY);
        try {
            wrap(directory, id, password, key);
            return key;
        } catch (IOException | GeneralSecurityException | RuntimeException | Error failure) {
            Arrays.fill(key, (byte) 0);
            throw failure;
        }
    }

    public static void wrap(Path directory, UUID id, char[] password, byte[] key)
            throws IOException, GeneralSecurityException {
        if (key.length != KEY) throw new IllegalArgumentException();
        byte[] salt = randomBytes(SALT);
        byte[] nonce = randomBytes(NONCE);
        byte[] data = new byte[SIZE];
        ByteBuffer.wrap(data).putInt(MAGIC).put((byte) VERSION)
                .putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits())
                .put(salt).put(nonce);
        byte[] wrapped = crypt(Cipher.ENCRYPT_MODE, password, salt, nonce, data, key);
        System.arraycopy(wrapped, 0, data, HEADER, wrapped.length);
        Files.write(directory.resolve("vault.meta"), data, StandardOpenOption.CREATE_NEW);
    }

    public static byte[] unlock(Path directory, UUID id, char[] password)
            throws IOException, GeneralSecurityException {
        byte[] data = new byte[SIZE];
        try (InputStream in = Files.newInputStream(directory.resolve("vault.meta"))) {
            new java.io.DataInputStream(in).readFully(data);
            if (in.read() != -1) throw new IOException("Unexpected vault metadata length");
        }
        ByteBuffer header = ByteBuffer.wrap(data);
        if (header.getInt() != MAGIC || header.get() != VERSION) {
            throw new IOException("Unsupported vault metadata");
        }
        if (!new UUID(header.getLong(), header.getLong()).equals(id)) {
            throw new IOException("Vault ID mismatch");
        }
        byte[] salt = new byte[SALT];
        byte[] nonce = new byte[NONCE];
        header.get(salt).get(nonce);
        return crypt(Cipher.DECRYPT_MODE, password, salt, nonce, data,
                Arrays.copyOfRange(data, HEADER, SIZE));
    }

    private static byte[] crypt(int mode, char[] password, byte[] salt, byte[] nonce,
                                byte[] data, byte[] input) throws GeneralSecurityException {
        if (password.length == 0) throw new IllegalArgumentException("Empty master password");
        byte[] kek = new byte[KEY];
        try {
            derive(password, salt, kek);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(mode, new SecretKeySpec(kek, "AES"), new GCMParameterSpec(TAG * 8, nonce));
            cipher.updateAAD(data, 0, HEADER);
            return cipher.doFinal(input);
        } finally {
            Arrays.fill(kek, (byte) 0);
        }
    }

    // Version 1 fixes the RFC 9106 second profile. Never take resource limits from the file.
    private static void derive(char[] password, byte[] salt, byte[] output) {
        Argon2Parameters params = new Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
                .withVersion(Argon2Parameters.ARGON2_VERSION_13)
                .withMemoryAsKB(65536).withIterations(3).withParallelism(4)
                .withSalt(salt).build();
        byte[] utf8 = PasswordConverter.UTF8.convert(password);
        try {
            Argon2BytesGenerator generator = new Argon2BytesGenerator();
            generator.init(params);
            generator.generateBytes(utf8, output);
        } finally {
            Arrays.fill(utf8, (byte) 0);
        }
    }

    private static byte[] randomBytes(int length) {
        byte[] bytes = new byte[length];
        RANDOM.nextBytes(bytes);
        return bytes;
    }
}
