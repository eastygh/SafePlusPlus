package ru.easty.androidx.safepp.crypto;

import java.security.SecureRandom;
import java.util.Set;

public final class PasswordGenerator {
    public static final int MIN = 8;
    public static final int MAX = 64;
    public static final int DEFAULT_LENGTH = 20;
    private static final SecureRandom RANDOM = new SecureRandom();

    public enum Group {
        LOWER("abcdefghijklmnopqrstuvwxyz"),
        UPPER("ABCDEFGHIJKLMNOPQRSTUVWXYZ"),
        DIGITS("0123456789"),
        SYMBOLS("!@#$%^&*()-_=+[]{}:;,.?/");

        final String characters;

        Group(String characters) {
            this.characters = characters;
        }
    }

    private PasswordGenerator() {}

    public static char[] generate(int length, Set<Group> groups) {
        if (length < MIN || length > MAX || groups.isEmpty()) {
            throw new IllegalArgumentException("Invalid password options");
        }
        StringBuilder alphabet = new StringBuilder();
        for (Group group : groups) alphabet.append(group.characters);
        char[] result = new char[length];
        // Reject entire candidates so every valid password has the same probability.
        do {
            for (int i = 0; i < length; i++) {
                result[i] = alphabet.charAt(RANDOM.nextInt(alphabet.length()));
            }
        } while (!containsAll(result, groups));
        return result;
    }

    private static boolean containsAll(char[] value, Set<Group> groups) {
        for (Group group : groups) {
            boolean found = false;
            for (char c : value) {
                if (group.characters.indexOf(c) >= 0) {
                    found = true;
                    break;
                }
            }
            if (!found) return false;
        }
        return true;
    }
}
