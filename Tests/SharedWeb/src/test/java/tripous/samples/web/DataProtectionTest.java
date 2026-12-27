/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.samples.web;

import java.security.GeneralSecurityException;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises protection with real in-memory Tink keys. */
class DataProtectionTest {
    private static final String APP = "MiniCrm.WebApi";
    private static final String ACCESS = "MiniCrm.Access.v1";
    private static final String REFRESH = "MiniCrm.Refresh.v1";

    //  ● Protection
    /** Preserves Unicode and empty text and randomizes repeated encryption. */
    @Test
    void roundTrip() throws Exception {
        var provider = DataProtectionProvider.createEphemeral(APP);
        var protector = provider.createProtector(ACCESS);
        for (String text : new String[] {"", "{\"Name\":\"Θεόδωρος 🔑\"}"}) {
            String token = protector.protect(text);
            assertTrue(token.matches("[A-Za-z0-9_-]+"));
            assertNotEquals(token, protector.protect(text));
            assertEquals(text, provider.createProtector(ACCESS).unprotect(token));
        }
    }
    /** Isolates purposes, applications and ambiguous name pairs even with the same key. */
    @Test
    void authenticatedContext() throws Exception {
        var key = DataProtectionProvider.newAead();
        var provider = new DataProtectionProvider(APP, () -> key);
        String token = provider.createProtector(ACCESS).protect("session");
        assertThrows(GeneralSecurityException.class, () -> provider.createProtector(REFRESH).unprotect(token));
        var other = new DataProtectionProvider("MiniErp.WebApi", () -> key);
        assertThrows(GeneralSecurityException.class, () -> other.createProtector(ACCESS).unprotect(token));
        var first = new DataProtectionProvider("a.b", () -> key).createProtector("c");
        var second = new DataProtectionProvider("a", () -> key).createProtector("b.c");
        String value = first.protect("session");
        assertThrows(GeneralSecurityException.class, () -> second.unprotect(value));
    }
    /** Each ephemeral provider owns a separate key. */
    @Test
    void independentKeys() throws Exception {
        var first = DataProtectionProvider.createEphemeral(APP).createProtector(ACCESS);
        var second = DataProtectionProvider.createEphemeral(APP).createProtector(ACCESS);
        String token = first.protect("session");
        assertThrows(GeneralSecurityException.class, () -> second.unprotect(token));
    }
    /** Invalid input and tampering produce one error without disclosing token contents. */
    @Test
    void rejectsInvalidTokens() throws Exception {
        var protector = DataProtectionProvider.createEphemeral(APP).createProtector(ACCESS);
        String token = protector.protect("session");
        byte[] bytes = Base64.getUrlDecoder().decode(token);
        bytes[bytes.length - 1] ^= 1;
        String altered = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        for (String input : new String[] {null, "", " ", "bad!", token + "=", token.substring(1), altered}) {
            var failure = assertThrows(GeneralSecurityException.class, () -> protector.unprotect(input));
            assertEquals("Invalid protected text.", failure.getMessage());
        }
    }
    /** Rejects missing names and ill-formed UTF-16 instead of substituting characters. */
    @Test
    void validatesText() throws Exception {
        var provider = DataProtectionProvider.createEphemeral(APP);
        for (String name : new String[] {null, "", "  ", "\u0085\u00A0\u202F", "\uD800"}) {
            assertThrows(IllegalArgumentException.class, () -> new DataProtectionProvider(name, () -> null));
            assertThrows(IllegalArgumentException.class, () -> provider.createProtector(name));
        }
        assertThrows(IllegalArgumentException.class, () -> provider.createProtector(ACCESS).protect("\uD800"));
    }
    /** Resolves the active ring per operation without accessing it during setup. */
    @Test
    void lazyKeySource() throws Exception {
        var key = DataProtectionProvider.newAead();
        var calls = new AtomicInteger();
        var protector = new DataProtectionProvider(APP, () -> {
            calls.incrementAndGet();
            return key;
        }).createProtector(ACCESS);
        assertEquals(0, calls.get());
        assertEquals("session", protector.unprotect(protector.protect("session")));
        assertEquals(2, calls.get());
    }
}
