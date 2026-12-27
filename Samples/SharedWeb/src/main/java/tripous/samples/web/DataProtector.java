/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.samples.web;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import java.util.Objects;
import java.util.function.Supplier;

import com.google.crypto.tink.Aead;

/** Protects UTF-8 text for one application and purpose. Session policy belongs to the caller. */
public final class DataProtector {
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private final Supplier<Aead> keySource;
    private final byte[] context;

    //  ● Construction
    /** Receives the key source and authenticated context from the provider. */
    DataProtector(Supplier<Aead> keySource, byte[] context) {
        this.keySource = keySource;
        this.context = context.clone();
    }

    //  ● Protection
    /** Returns an authenticated, unpadded Base64 URL token. */
    public String protect(String plainText) throws GeneralSecurityException {
        Objects.requireNonNull(plainText);
        if (!StandardCharsets.UTF_8.newEncoder().canEncode(plainText))
            throw new IllegalArgumentException("Invalid Unicode text.");
        return ENCODER.encodeToString(keySource.get().encrypt(plainText.getBytes(StandardCharsets.UTF_8), context));
    }
    /** Rejects malformed, noncanonical and unauthenticated tokens with the same error. */
    public String unprotect(String protectedText) throws GeneralSecurityException {
        byte[] ciphertext;
        try {
            ciphertext = Base64.getUrlDecoder().decode(protectedText == null ? "" : protectedText);
        } catch (IllegalArgumentException failure) {
            throw new GeneralSecurityException("Invalid protected text.");
        }
        if (ciphertext.length == 0 || !ENCODER.encodeToString(ciphertext).equals(protectedText))
            throw new GeneralSecurityException("Invalid protected text.");

        Aead aead = keySource.get();
        try {
            return new String(aead.decrypt(ciphertext, context), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException failure) {
            throw new GeneralSecurityException("Invalid protected text.");
        }
    }
}
