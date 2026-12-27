/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package passwordmanager.services;

import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import tripous.Sec;
import tripous.data.Config;
import tripous.data.Db;
import tripous.data.DbConfig;
import tripous.data.DbIni;
import tripous.data.SqlStore;
import tripous.data.SqlStores;
import tripous.data.SqlTransactionContext;
import tripous.data.TripousBusinessException;

import static java.nio.charset.StandardCharsets.UTF_8;

/** Owns the unlocked demo key and the persistent master password parameters. */
public final class VaultService {
    private static final String salt = "PasswordManager.MasterSalt";
    private static final String hash = "PasswordManager.MasterHash";
    private static final String rounds = "PasswordManager.KdfIterations";
    private static final byte[] exportPurpose = "PasswordManager.Export.v1".getBytes(UTF_8);
    private static final String prefix = "v1:";
    private static final SecureRandom random = new SecureRandom();
    private static byte[] key;
    private static Parameters active;

    private record Parameters(String saltText, String verifier, int iterations) {
    }

    //  ● Master parameters
    /** Refuses invalid or excessive work factors before invoking PBKDF2. */
    private static int iterations(String value) {
        int count = Integer.parseInt(value);
        if (count < 1 || count > 10000000) {
            throw new TripousBusinessException("Invalid vault iteration count.");
        }
        return count;
    }
    /** Reads all entries together, distinguishing missing entries from SQL nulls. */
    private static Parameters read(SqlStore store, SqlTransactionContext tx) throws SQLException {
        String entry = DbConfig.sysDbIniEntryField();
        String sql = "select " + entry + ", " + DbConfig.sysDbIniValueField() + " from "
                + DbConfig.sysDbIniTableName() + " where " + entry + " in ('" + salt + "', '" + hash + "', '" + rounds + "')";
        var values = new HashMap<String, String>();
        for (var row : store.select(tx, sql).rows()) {
            values.put((String) row.get(0), (String) row.get(1));
        }
        if (values.isEmpty() && ((Number) store.selectResult(tx, "select count(*) from Credential", 0)).longValue() == 0) {
            return null;
        }
        if (values.size() == 3 && !values.containsValue(null)) {
            try {
                String saltText = values.get(salt);
                String verifier = values.get(hash);
                if (Base64.getDecoder().decode(saltText).length == 16 && Base64.getDecoder().decode(verifier).length == 32) {
                    return new Parameters(saltText, verifier, iterations(values.get(rounds)));
                }
            } catch (IllegalArgumentException ex) {
                // Invalid encodings and malformed counts must never trigger setup.
            }
        }
        throw new TripousBusinessException("Vault settings are missing or damaged. Restore the original database.");
    }
    /** Uses one snapshot even if a different process initializes the vault. */
    private static Parameters read() throws SQLException {
        var store = SqlStores.createDefaultSqlStore();
        try (var tx = store.beginTransactionContext()) {
            var result = read(store, tx);
            tx.commit();
            return result;
        }
    }
    /** Computes the same domain-specific verifier as the C# demo. */
    private static byte[] verifier(byte[] candidate) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            digest.update("PasswordManager.MasterVerifier.v1".getBytes(UTF_8));
            return digest.digest(candidate);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException(ex);
        }
    }
    /** Rejects field access after locking. */
    private static void requireKey() {
        if (key == null) {
            throw new TripousBusinessException("The vault is locked.");
        }
    }

    //  ● Construction
    /** Prevents instantiation. */
    private VaultService() {
    }

    //  ● Master password
    /** Returns false only for an uninitialized vault without credentials. */
    public static boolean hasMasterPassword() throws SQLException {
        return read() != null;
    }
    /** Returns an error message or an empty string on success. */
    public static String validateMasterPassword(String password) throws SQLException {
        int minimum = Integer.parseInt(Config.getValue("PasswordManager.MinimumPasswordLength"));
        if (password == null || password.isBlank() || password.length() < minimum) {
            return "The master password must be at least " + minimum + " characters long.";
        }
        if (password.codePoints().noneMatch(Character::isUpperCase)) {
            return "The master password must contain at least one uppercase letter.";
        }
        if (password.codePoints().noneMatch(Character::isLowerCase)) {
            return "The master password must contain at least one lowercase letter.";
        }
        return password.codePoints().anyMatch(Character::isDigit) ? "" : "The master password must contain at least one digit.";
    }
    /** Publishes the key only after all three initial settings have committed together. */
    public static synchronized void createMasterPassword(String password) throws SQLException {
        String error = validateMasterPassword(password);
        if (!error.isEmpty()) {
            throw new TripousBusinessException(error);
        }
        var ini = new DbIni(Db.getDefaultConnectionInfo());
        var store = SqlStores.createDefaultSqlStore();
        int count = iterations(Config.getValue(rounds));
        byte[] bytes = new byte[16];
        random.nextBytes(bytes);
        String saltText = Base64.getEncoder().encodeToString(bytes);
        byte[] candidate = Sec.deriveKey(password, saltText, count);
        try {
            var params = new Parameters(saltText, Base64.getEncoder().encodeToString(verifier(candidate)), count);
            store.execSql(tx -> {
                if (read(store, tx) != null) {
                    throw new TripousBusinessException("The vault already has a master password.");
                }
                ini.writeString(tx, salt, params.saltText());
                ini.writeString(tx, hash, params.verifier());
                ini.writeInteger(tx, rounds, count);
            });
            lock();
            key = candidate.clone();
            active = params;
        } finally {
            Arrays.fill(candidate, (byte) 0);
        }
    }
    /** Verifies against the original iteration count even after a policy change. */
    public static synchronized boolean unlock(String password) throws SQLException {
        lock();
        var params = read();
        if (params == null || password == null || password.isEmpty()) {
            return false;
        }
        byte[] candidate = Sec.deriveKey(password, params.saltText(), params.iterations());
        try {
            if (!MessageDigest.isEqual(verifier(candidate), Base64.getDecoder().decode(params.verifier()))) {
                return false;
            }
            key = candidate.clone();
            active = params;
            return true;
        } finally {
            Arrays.fill(candidate, (byte) 0);
        }
    }
    /** Clears the session key on lock and shutdown. */
    public static synchronized void lock() {
        if (key != null) {
            Arrays.fill(key, (byte) 0);
            key = null;
        }
        active = null;
    }
    /** Reports whether a session key is available. */
    public static synchronized boolean isUnlocked() {
        return key != null;
    }
    /** Checks that the current transaction belongs to the unlocked vault. */
    public static synchronized void checkVault(SqlStore store, SqlTransactionContext tx) throws SQLException {
        requireKey();
        if (!active.equals(read(store, tx))) {
            throw new TripousBusinessException("This database does not match the unlocked vault.");
        }
    }

    //  ● Credential fields
    /** Treats every nonempty input as plaintext, including literal v1: prefixes. */
    public static String encrypt(String text) {
        return encrypt(text, null);
    }
    /** Binds a complete snapshot to its intended use. */
    static String encryptExport(String text) {
        return encrypt(text, exportPurpose);
    }
    /** Writes nonce, tag and ciphertext in the demo format. */
    private static synchronized String encrypt(String text, byte[] purpose) {
        requireKey();
        if (text == null || text.isEmpty()) {
            return "";
        }
        byte[] nonce = new byte[12];
        random.nextBytes(nonce);
        byte[] input = text.getBytes(UTF_8);
        try {
            var cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
            if (purpose != null) {
                cipher.updateAAD(purpose);
            }
            byte[] encrypted = cipher.doFinal(input);
            int length = encrypted.length - 16;
            byte[] payload = ByteBuffer.allocate(12 + encrypted.length).put(nonce)
                    .put(encrypted, length, 16).put(encrypted, 0, length).array();
            return prefix + Base64.getEncoder().encodeToString(payload);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException(ex);
        } finally {
            Arrays.fill(input, (byte) 0);
        }
    }
    /** Authenticates the nonce, tag and ciphertext layout used by the demo. */
    public static String decrypt(String text) {
        return decrypt(text, null);
    }
    /** Rejects field ciphertext presented as a complete vault export. */
    static String decryptExport(String text) {
        return decrypt(text, exportPurpose);
    }
    /** Verifies the purpose and tag before exposing any plaintext. */
    private static synchronized String decrypt(String text, byte[] purpose) {
        requireKey();
        if (purpose == null && (text == null || text.isEmpty())) {
            return "";
        }
        try {
            if (text == null || !text.startsWith(prefix)) {
                throw new IllegalArgumentException();
            }
            byte[] payload = Base64.getDecoder().decode(text.substring(prefix.length()));
            if (payload.length < 28) {
                throw new IllegalArgumentException();
            }
            var cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, payload, 0, 12));
            byte[] input = ByteBuffer.allocate(payload.length - 12).put(payload, 28, payload.length - 28)
                    .put(payload, 12, 16).array();
            if (purpose != null) {
                cipher.updateAAD(purpose);
            }
            byte[] plain = cipher.doFinal(input);
            try {
                return new String(plain, UTF_8);
            } finally {
                Arrays.fill(plain, (byte) 0);
            }
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            throw new TripousBusinessException("The vault data could not be authenticated.");
        }
    }
    /** Generates a twenty-character password. */
    public static String generatePassword() {
        return generatePassword(20);
    }
    /** Samples the demo alphabet uniformly. */
    public static String generatePassword(int length) {
        String chars = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789!@#$%";
        var result = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            result.append(chars.charAt(random.nextInt(chars.length())));
        }
        return result.toString();
    }
}
