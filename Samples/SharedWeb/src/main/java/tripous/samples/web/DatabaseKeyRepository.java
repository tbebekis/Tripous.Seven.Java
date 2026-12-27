/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.samples.web;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

import com.google.crypto.tink.Aead;
import com.google.crypto.tink.InsecureSecretKeyAccess;
import com.google.crypto.tink.KeysetHandle;
import com.google.crypto.tink.RegistryConfiguration;
import com.google.crypto.tink.TinkProtoKeysetFormat;
import com.google.crypto.tink.aead.AeadConfig;
import com.google.crypto.tink.aead.PredefinedAeadParameters;
import tripous.data.DbConnectionInfo;

/** Append-only Tink key ring shared by the web hosts of one application database. */
public final class DatabaseKeyRepository {
    private static final Duration LIFETIME = Duration.ofDays(90);
    private static final Duration PROPAGATION = Duration.ofDays(2);
    private static final Duration CACHE_LIFETIME = Duration.ofHours(24);
    private final Supplier<DbConnectionInfo> connection;
    private final Supplier<Instant> clock;
    private final KeyCertificate certificate;
    private Aead current;
    private Instant refreshAt;

    /** A successor can already be available for reads before it becomes primary. */
    private record Ring(List<KeysetHandle> keys, int primaryId, Instant nextChange) {
    }

    /** Database values are kept verbatim for the certificate label. */
    private record Entry(String created, String xml) {
    }

    //  ● Key storage
    /** Uses predictable generation IDs so the primary key arbitrates competing rotations. */
    private static String id(int generation) {
        return "tink-v1-" + generation;
    }
    /** Keeps one small protobuf keyset per XML entry, with explicit storage mode. */
    private String encode(KeysetHandle handle, String label) throws GeneralSecurityException {
        byte[] raw = TinkProtoKeysetFormat.serializeKeyset(handle, InsecureSecretKeyAccess.get(), RegistryConfiguration.get());
        try {
            byte[] data = certificate == null ? raw : certificate.transform(raw, label.getBytes(StandardCharsets.UTF_8), true);
            return prefix() + Base64.getEncoder().encodeToString(data) + "</key>";
        } finally {
            Arrays.fill(raw, (byte) 0);
        }
    }
    /** Refuses implicit transitions between clear and certificate-protected storage. */
    private String prefix() {
        return certificate == null ? "<key mode=\"clear\">" : "<key mode=\"rsa-oaep-256\">";
    }
    /** Accepts only our fixed envelope without invoking a general XML parser. */
    private KeysetHandle decode(String xml, String label) throws GeneralSecurityException {
        if (!xml.startsWith(prefix()) || !xml.endsWith("</key>"))
            throw new GeneralSecurityException("Unexpected key storage format.");
        byte[] data = Base64.getDecoder().decode(xml.substring(prefix().length(), xml.length() - 6));
        byte[] raw = certificate == null ? data : certificate.transform(data, label.getBytes(StandardCharsets.UTF_8), false);
        try {
            var handle = TinkProtoKeysetFormat.parseKeyset(raw, InsecureSecretKeyAccess.get(), RegistryConfiguration.get());
            if (handle.size() != 1 || !PredefinedAeadParameters.AES256_GCM.equals(handle.getPrimary().getKey().getParameters()))
                throw new GeneralSecurityException("Unexpected data protection key.");
            return handle;
        } finally {
            Arrays.fill(raw, (byte) 0);
        }
    }

    //  ● Database access
    /** Reads outside SqlStore diagnostics so key material never enters statement logs. */
    private Ring load(DbConnectionInfo info, Instant now) throws SQLException, GeneralSecurityException {
        var settings = info.getSqlProvider().normalizeConnectionString(info.jdbcConnectionSettings());
        var keys = new ArrayList<KeysetHandle>();
        var entries = new HashMap<String, Entry>();
        try (var db = DriverManager.getConnection(settings.url(), settings.properties());
             var query = db.prepareStatement("select Id, FriendlyName, Xml from DataProtectionKey")) {
            query.setQueryTimeout(info.commandTimeoutSeconds());
            try (var rows = query.executeQuery()) {
                while (rows.next())
                    entries.put(rows.getString(1), new Entry(rows.getString(2), rows.getString(3)));
            }
        }
        Instant lastExpiry = null;
        Instant activeExpiry = null;
        int primaryId = 0;
        for (int i = 1; i <= entries.size(); i++) {
            var entry = entries.get(id(i));
            if (entry == null)
                throw new GeneralSecurityException("Missing key generation.");
            Instant created = Instant.parse(entry.created());
            if (lastExpiry != null && created.isBefore(lastExpiry.minus(PROPAGATION)))
                throw new GeneralSecurityException("Invalid key creation time.");
            var key = decode(entry.xml(), id(i) + ":" + entry.created());
            if (key.getPrimary().getId() != i)
                throw new GeneralSecurityException("Unexpected key generation.");
            keys.add(key);
            // An early successor starts at its predecessor's expiry. A late one starts immediately.
            boolean active = lastExpiry == null || !now.isBefore(lastExpiry) && !now.isBefore(created);
            lastExpiry = created.plus(LIFETIME);
            if (active) {
                primaryId = i;
                activeExpiry = lastExpiry;
            }
        }
        if (lastExpiry == null || !now.isBefore(lastExpiry.minus(PROPAGATION))) {
            var key = KeysetHandle.newBuilder().setConfiguration(RegistryConfiguration.get())
                    .addEntry(KeysetHandle.generateEntryFromParameters(PredefinedAeadParameters.AES256_GCM)
                            .withFixedId(keys.size() + 1).makePrimary()).build();
            String name = id(keys.size() + 1);
            String label = name + ":" + now;
            String xml = encode(key, label);
            if (!key.equalsKeyset(decode(xml, label)))
                throw new GeneralSecurityException("Cannot round-trip the data protection key.");
            try (var db = DriverManager.getConnection(settings.url(), settings.properties());
                 var insert = db.prepareStatement("insert into DataProtectionKey (Id, FriendlyName, Xml) values (?, ?, ?)")) {
                insert.setQueryTimeout(info.commandTimeoutSeconds());
                insert.setString(1, name);
                insert.setString(2, now.toString());
                insert.setString(3, xml);
                if (insert.executeUpdate() != 1)
                    throw new SQLException("Could not store the data protection key.");
            }
            keys.add(key);
            if (lastExpiry == null || !now.isBefore(lastExpiry)) {
                primaryId = keys.size();
                activeExpiry = now.plus(LIFETIME);
            }
        }
        Instant nextChange = primaryId == keys.size() ? activeExpiry.minus(PROPAGATION) : activeExpiry;
        return new Ring(keys, primaryId, nextChange);
    }
    /** A competing process may have committed the same generation. Reload its key once. */
    private Ring refresh(DbConnectionInfo info, Instant now) throws GeneralSecurityException, SQLException {
        try {
            return load(info, now);
        } catch (SQLException failure) {
            if (!info.getSqlProvider().isUniqueConstraintViolation(failure))
                throw failure;
            return load(info, now);
        }
    }

    //  ● Construction
    /** Stores unencrypted keysets. Restrict access to the database and backups. */
    public DatabaseKeyRepository(Supplier<DbConnectionInfo> connection) {
        this(connection, null, Instant::now);
    }
    /** Protects stored keys with the supplied PKCS12 certificate. */
    public DatabaseKeyRepository(Supplier<DbConnectionInfo> connection, Path path, char[] password)
            throws IOException, GeneralSecurityException {
        this(connection, new KeyCertificate(path, password), Instant::now);
    }
    /** Allows deterministic tests of the rotation boundary. */
    DatabaseKeyRepository(Supplier<DbConnectionInfo> connection, KeyCertificate certificate, Supplier<Instant> clock) {
        this.connection = Objects.requireNonNull(connection);
        this.certificate = certificate;
        this.clock = Objects.requireNonNull(clock);
    }

    //  ● Rotation
    /** Refreshes on demand at least daily and at preparation and activation boundaries. */
    synchronized Aead activeRing() {
        Instant now = clock.get();
        if (current != null && now.isBefore(refreshAt))
            return current;
        current = null;
        var info = connection.get();
        if (info == null)
            throw new IllegalStateException("The application database is not ready.");
        try {
            AeadConfig.register();
            var ring = refresh(info, now);
            var builder = KeysetHandle.newBuilder().setConfiguration(RegistryConfiguration.get());
            for (var key : ring.keys()) {
                var primary = key.getPrimary();
                var entry = KeysetHandle.importKey(primary.getKey()).withFixedId(primary.getId());
                if (primary.getId() == ring.primaryId())
                    entry.makePrimary();
                builder.addEntry(entry);
            }
            current = builder.build().getPrimitive(RegistryConfiguration.get(), Aead.class);
            Instant daily = now.plus(CACHE_LIFETIME);
            refreshAt = daily.isBefore(ring.nextChange()) ? daily : ring.nextChange();
            return current;
        } catch (Exception failure) {
            // Provider diagnostics may contain bound key material.
            throw new IllegalStateException("Cannot load or rotate the data protection key ring.");
        }
    }
}
