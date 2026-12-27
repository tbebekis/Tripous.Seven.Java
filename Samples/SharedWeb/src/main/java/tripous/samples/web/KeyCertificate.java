/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.samples.web;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.MGF1ParameterSpec;
import javax.crypto.Cipher;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;

/** Protects individual small Tink keysets with a dedicated RSA certificate. */
final class KeyCertificate {
    private final X509Certificate certificate;
    private final PrivateKey privateKey;

    //  ● Construction
    /** Requires one unambiguous PKCS12 private key entry. */
    KeyCertificate(Path path, char[] password) throws IOException, GeneralSecurityException {
        var store = KeyStore.getInstance("PKCS12");
        try (var input = Files.newInputStream(path)) {
            store.load(input, password);
        }
        String alias = null;
        var aliases = store.aliases();
        while (aliases.hasMoreElements()) {
            String name = aliases.nextElement();
            if (store.isKeyEntry(name)) {
                if (alias != null)
                    throw new GeneralSecurityException("Multiple data protection keys in certificate store.");
                alias = name;
            }
        }
        if (alias == null || !(store.getKey(alias, password) instanceof PrivateKey key)
                || !(store.getCertificate(alias) instanceof X509Certificate cert)
                || !(cert.getPublicKey() instanceof RSAPublicKey rsa) || rsa.getModulus().bitLength() < 2048
                || !"RSA".equals(key.getAlgorithm()))
            throw new GeneralSecurityException("Data protection requires an RSA private key of at least 2048 bits.");
        certificate = cert;
        privateKey = key;
    }

    //  ● Key protection
    /** Binds the generation and creation time to the wrapped key via the OAEP label. */
    byte[] transform(byte[] value, byte[] label, boolean encrypt) throws GeneralSecurityException {
        var cipher = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
        var parameters = new OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256,
                new PSource.PSpecified(label));
        if (encrypt) {
            certificate.checkValidity();
            cipher.init(Cipher.ENCRYPT_MODE, certificate.getPublicKey(), parameters);
        } else {
            cipher.init(Cipher.DECRYPT_MODE, privateKey, parameters);
        }
        return cipher.doFinal(value);
    }
}
