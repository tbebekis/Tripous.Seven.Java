/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;

/** Password hashing and key derivation compatible with Tripous.Seven for C#. */
public final class Sec {
    private static final SecureRandom random = new SecureRandom();

    //  ● Conversion
    /** Accepts the same whitespace and required Base64 padding as Convert.FromBase64String. */
    private static byte[] decode(String text) {
        String encoded = text.replace(" ", "").replace("\t", "").replace("\r", "").replace("\n", "");
        if (encoded.length() % 4 != 0) {
            throw new IllegalArgumentException("Invalid Base64 length.");
        }
        return Base64.getDecoder().decode(encoded);
    }

    //  ● Construction
    /** Prevents instantiation. */
    private Sec() {
    }

    //  ● Passwords
    /** Returns 16 random bytes encoded in standard Base64. */
    public static String createSalt() {
        byte[] salt = new byte[16];
        random.nextBytes(salt);
        return Base64.getEncoder().encodeToString(salt);
    }
    /** Derives a 32-byte PBKDF2-HMAC-SHA256 key. The caller owns the returned bytes. */
    public static byte[] deriveKey(String passwordPlainText, String saltBase64, int iterations) {
        Objects.requireNonNull(passwordPlainText, "passwordPlainText");
        if (!StandardCharsets.UTF_8.newEncoder().canEncode(passwordPlainText)) {
            throw new IllegalArgumentException("Invalid Unicode password.");
        }
        byte[] salt = decode(saltBase64);
        char[] password = passwordPlainText.toCharArray();
        PBEKeySpec spec;
        try {
            spec = new PBEKeySpec(password, salt, iterations, 256);
        } finally {
            Arrays.fill(password, '\0');
        }
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Cannot derive the Tripous password key.", ex);
        } finally {
            spec.clearPassword();
        }
    }
    /** Returns the derived key in standard Base64, preserving all password characters. */
    public static String hashPassword(String passwordPlainText, String saltBase64, int iterations) {
        byte[] key = deriveKey(passwordPlainText, saltBase64, iterations);
        try {
            return Base64.getEncoder().encodeToString(key);
        } finally {
            Arrays.fill(key, (byte) 0);
        }
    }
    /** Compares the derived key with the decoded stored hash using the JDK digest comparison. */
    public static boolean verifyPassword(String passwordPlainText, String passwordHashBase64,
                                         String saltBase64, int iterations) {
        byte[] expected = decode(passwordHashBase64);
        try {
            byte[] actual = deriveKey(passwordPlainText, saltBase64, iterations);
            try {
                return MessageDigest.isEqual(actual, expected);
            } finally {
                Arrays.fill(actual, (byte) 0);
            }
        } finally {
            Arrays.fill(expected, (byte) 0);
        }
    }
}
