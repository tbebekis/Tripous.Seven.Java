/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;

/** Password hashing, key derivation and authenticated encryption compatible with Tripous.Seven for C#. */
public final class Sec {
    private static final SecureRandom random = new SecureRandom();
    private static final int NONCE_LENGTH = 12;
    private static final int TAG_LENGTH = 16;
    private static final int HEADER_LENGTH = NONCE_LENGTH + TAG_LENGTH;

    //  ● Conversion
    /** Accepts the same whitespace and required Base64 padding as Convert.FromBase64String. */
    private static byte[] decode(String text) {
        String encoded = text.replace(" ", "").replace("\t", "").replace("\r", "").replace("\n", "");
        if (encoded.length() % 4 != 0) {
            throw new IllegalArgumentException("Invalid Base64 length.");
        }
        return Base64.getDecoder().decode(encoded);
    }

    //  ● Cipher setup
    /** Initializes a fresh AES-GCM cipher using the first twelve bytes as the nonce. */
    private static Cipher createCipher(int mode, byte[] nonce, String passwordPlainText, String saltBase64,
                                       int iterations) throws GeneralSecurityException {
        byte[] key = deriveKey(passwordPlainText, saltBase64, iterations);
        try {
            var cipher = Cipher.getInstance("AES/GCM/NoPadding");
            var params = new GCMParameterSpec(TAG_LENGTH * Byte.SIZE, nonce, 0, NONCE_LENGTH);
            cipher.init(mode, new SecretKeySpec(key, "AES"), params);
            return cipher;
        } finally {
            Arrays.fill(key, (byte) 0);
        }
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

    //  ● Authenticated encryption
    /**
     * Encrypts UTF-8 text with a fresh nonce and returns the C# Base64 payload.
     * Keep the salt and iteration count separately for decryption.
     */
    public static String encrypt(String plainText, String passwordPlainText, String saltBase64, int iterations) {
        Objects.requireNonNull(plainText, "plainText");
        byte[] nonce = new byte[NONCE_LENGTH];
        random.nextBytes(nonce);
        try {
            var cipher = createCipher(Cipher.ENCRYPT_MODE, nonce, passwordPlainText, saltBase64, iterations);
            // Encoding.UTF8 replaces unpaired UTF-16 surrogates with the Unicode replacement character.
            byte[] plain = plainText.replaceAll("\\p{Cs}", "\uFFFD").getBytes(StandardCharsets.UTF_8);
            try {
                byte[] sealed = cipher.doFinal(plain);
                // The JDK appends the tag. Tripous places it immediately after the nonce.
                int length = sealed.length - TAG_LENGTH;
                byte[] payload = ByteBuffer.allocate(NONCE_LENGTH + sealed.length)
                        .put(nonce).put(sealed, length, TAG_LENGTH).put(sealed, 0, length).array();
                return Base64.getEncoder().encodeToString(payload);
            } finally {
                Arrays.fill(plain, (byte) 0);
            }
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Cannot encrypt the Tripous message.", ex);
        }
    }
    /**
     * Authenticates and decrypts a Base64 payload containing the nonce, tag and ciphertext.
     * @throws IllegalArgumentException for malformed Base64 or an incomplete header
     * @throws SecurityException if authentication fails
     */
    public static String decrypt(String cipherTextBase64, String passwordPlainText, String saltBase64, int iterations) {
        byte[] payload = decode(cipherTextBase64);
        if (payload.length < HEADER_LENGTH) {
            throw new IllegalArgumentException("Invalid encrypted payload.");
        }
        try {
            var cipher = createCipher(Cipher.DECRYPT_MODE, payload, passwordPlainText, saltBase64, iterations);
            byte[] sealed = ByteBuffer.allocate(payload.length - NONCE_LENGTH)
                    .put(payload, HEADER_LENGTH, payload.length - HEADER_LENGTH)
                    .put(payload, NONCE_LENGTH, TAG_LENGTH).array();
            byte[] plain = cipher.doFinal(sealed);
            try {
                return new String(plain, StandardCharsets.UTF_8);
            } finally {
                Arrays.fill(plain, (byte) 0);
            }
        } catch (AEADBadTagException ex) {
            throw new SecurityException("Cannot authenticate the Tripous message.", ex);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Cannot decrypt the Tripous message.", ex);
        }
    }
}
