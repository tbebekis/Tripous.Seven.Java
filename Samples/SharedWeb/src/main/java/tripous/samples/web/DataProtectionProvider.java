/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.samples.web;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Objects;
import java.util.function.Supplier;

import com.google.crypto.tink.Aead;
import com.google.crypto.tink.KeysetHandle;
import com.google.crypto.tink.RegistryConfiguration;
import com.google.crypto.tink.aead.AeadConfig;
import com.google.crypto.tink.aead.PredefinedAeadParameters;
import tripous.Strings;

/** Creates purpose-specific protectors within one web application's key ring. */
public final class DataProtectionProvider {
    private final byte[] application;
    private final Supplier<Aead> keySource;

    //  ● Context
    /** Preserves exact names and rejects text that UTF-8 would silently replace. */
    private static byte[] encodeName(String name) {
        if (Strings.isBlank(name) || !StandardCharsets.UTF_8.newEncoder().canEncode(name))
            throw new IllegalArgumentException("A valid application name and purpose are required.");
        return name.getBytes(StandardCharsets.UTF_8);
    }

    //  ● Construction
    /** Uses a persistent key ring shared by the hosts of one application. */
    public DataProtectionProvider(String applicationName, DatabaseKeyRepository repository) {
        this(applicationName, repository::activeRing);
    }
    /** Defers access to the current key ring until a protection operation. */
    DataProtectionProvider(String applicationName, Supplier<Aead> keySource) {
        application = encodeName(applicationName);
        this.keySource = Objects.requireNonNull(keySource);
    }

    //  ● Protection
    /** Creates an isolated in-memory provider. Its tokens cannot survive a restart. */
    public static DataProtectionProvider createEphemeral(String applicationName) throws GeneralSecurityException {
        var aead = newAead();
        return new DataProtectionProvider(applicationName, () -> aead);
    }
    /** Generates a fresh Tink key for an isolated key ring. */
    static Aead newAead() throws GeneralSecurityException {
        AeadConfig.register();
        var configuration = RegistryConfiguration.get();
        var handle = KeysetHandle.generateNew(PredefinedAeadParameters.AES256_GCM, configuration);
        return handle.getPrimitive(configuration, Aead.class);
    }
    /** Loads the current key ring without issuing a token. Later operations retry a failed load. */
    public void preload() {
        keySource.get();
    }
    /** Binds both names to the ciphertext with length prefixes to prevent ambiguous pairs. */
    public DataProtector createProtector(String purpose) {
        byte[] usage = encodeName(purpose);
        byte[] context = ByteBuffer.allocate(2 * Integer.BYTES + application.length + usage.length)
                .putInt(application.length).put(application)
                .putInt(usage.length).put(usage).array();
        return new DataProtector(keySource, context);
    }
}
