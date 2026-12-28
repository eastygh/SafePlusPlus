package ru.easty.androidx.safepp.vault;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.UUID;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.spec.GCMParameterSpec;

/** Device-local binding. Only the authenticated Cipher returned by BiometricPrompt may finish it. */
public final class BiometricKey {
    private static final String PROVIDER = "AndroidKeyStore";
    private final String alias;
    private final Path file;

    public BiometricKey(Path root, UUID id) {
        alias = "safepp.bio." + id;
        file = root.resolve(id.toString()).resolve("biometric.bin");
    }

    private KeyStore store() throws GeneralSecurityException, IOException {
        KeyStore store = KeyStore.getInstance(PROVIDER);
        store.load(null);
        return store;
    }

    public boolean enabled() {
        return Files.isRegularFile(file);
    }

    public Cipher prepare(boolean enroll) throws GeneralSecurityException, IOException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        if (enroll) {
            if (enabled()) throw new GeneralSecurityException("Already enrolled");
            KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER);
            generator.init(new KeyGenParameterSpec.Builder(alias,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setUserAuthenticationRequired(true)
                    .setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
                    .setInvalidatedByBiometricEnrollment(true).build());
            cipher.init(Cipher.ENCRYPT_MODE, generator.generateKey());
        } else {
            byte[] data = read();
            cipher.init(Cipher.DECRYPT_MODE, store().getKey(alias, null),
                    new GCMParameterSpec(128, data, 0, 12));
        }
        return cipher;
    }

    private byte[] read() throws IOException {
        if (Files.size(file) != 60) throw new IOException("Invalid biometric binding");
        return Files.readAllBytes(file);
    }

    void bind(Cipher authenticated, byte[] key) throws GeneralSecurityException, IOException {
        byte[] iv = authenticated.getIV();
        if (iv.length != 12) throw new GeneralSecurityException("Invalid nonce");
        byte[] data = new byte[60];
        System.arraycopy(iv, 0, data, 0, iv.length);
        if (authenticated.doFinal(key, 0, key.length, data, 12) != 48) {
            throw new GeneralSecurityException("Invalid wrapped key");
        }
        Path temp = Files.createTempFile(file.getParent(), ".binding", ".tmp");
        try {
            Files.write(temp, data);
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    byte[] unwrap(Cipher authenticated) throws GeneralSecurityException, IOException {
        return authenticated.doFinal(read(), 12, 48);
    }

    public void disable() throws GeneralSecurityException, IOException {
        store().deleteEntry(alias);
        Files.deleteIfExists(file);
    }
}
