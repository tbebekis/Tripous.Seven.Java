/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package passwordmanager.services;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Objects;

import tripous.Json;
import tripous.JsonOptions;
import tripous.SysConfig;
import tripous.data.DataRow;
import tripous.data.SqlParams;
import tripous.data.SqlStore;
import tripous.data.SqlTransactionContext;
import tripous.data.TripousBusinessException;

/** Transfers encrypted rows between snapshots of the same vault. */
public final class CredentialTransferService {
    private static final JsonOptions options = new JsonOptions();

    //  ● Row conversion
    /** Preserves category identifiers used by credentials. */
    private static CredentialTransferCategoryRow createCategoryRow(DataRow row) {
        var category = new CredentialTransferCategoryRow();
        category.setId(((Number) row.get("Id")).intValue());
        category.setName((String) row.get("Name"));
        category.setDisplayOrder(((Number) row.get("DisplayOrder")).intValue());
        return category;
    }
    /** Reads stored ciphertext directly, bypassing the editing module. */
    private static CredentialTransferRow createCredentialRow(DataRow row) {
        var item = new CredentialTransferRow();
        item.setId((String) row.get("Id"));
        item.setCategoryId(((Number) row.get("CategoryId")).intValue());
        item.setTitle((String) row.get("Title"));
        item.setUserName(Objects.toString(row.get("UserName"), ""));
        item.setUrl(Objects.toString(row.get("Url"), ""));
        item.setPassword(Objects.toString(row.get("Password"), ""));
        item.setNotes(Objects.toString(row.get("Notes"), ""));
        item.setCreatedAt((LocalDateTime) row.get("CreatedAt"));
        item.setUpdatedAt((LocalDateTime) row.get("UpdatedAt"));
        return item;
    }
    /** Inserts a category in the replacement transaction. */
    private static void insertCategory(SqlStore store, SqlTransactionContext tx, CredentialTransferCategoryRow item)
            throws SQLException {
        store.execSql(tx, "insert into Category (Id, Name, DisplayOrder) values (:Id, :Name, :DisplayOrder)",
                new SqlParams().add("Id", item.id()).add("Name", item.name()).add("DisplayOrder", item.displayOrder()));
    }
    /** Retains the original ciphertext and timestamps. */
    private static void insertCredential(SqlStore store, SqlTransactionContext tx, CredentialTransferRow item)
            throws SQLException {
        String sql = """
                insert into Credential (Id, CategoryId, Title, UserName, Url, Password, Notes, CreatedAt, UpdatedAt)
                values (:Id, :CategoryId, :Title, :UserName, :Url, :Password, :Notes, :CreatedAt, :UpdatedAt)
                """;
        store.execSql(tx, sql, new SqlParams().add("Id", item.id()).add("CategoryId", item.categoryId())
                .add("Title", item.title()).add("UserName", item.userName()).add("Url", item.url())
                .add("Password", item.password()).add("Notes", item.notes())
                .add("CreatedAt", item.createdAt()).add("UpdatedAt", item.updatedAt()));
    }

    //  ● Validation
    /** Prevents a damaged stored field from being included in an authenticated export. */
    private static void validate(CredentialTransferFile file) {
        if (file == null || file.categories() == null || file.credentials() == null) {
            throw new TripousBusinessException("Incomplete vault export.");
        }
        var categories = new HashSet<Integer>();
        var names = new HashSet<String>();
        for (var category : file.categories()) {
            if (category == null || category.name() == null || category.name().isBlank()
                    || !categories.add(category.id()) || !names.add(category.name())) {
                throw new TripousBusinessException("Invalid category in the vault export.");
            }
        }
        var ids = new HashSet<String>();
        for (var item : file.credentials()) {
            if (item == null || item.id() == null || item.id().isBlank() || !ids.add(item.id())
                    || !categories.contains(item.categoryId()) || item.password() == null || item.notes() == null
                    || item.title() == null || item.title().isBlank() || item.createdAt() == null || item.updatedAt() == null) {
                throw new TripousBusinessException("Invalid credential in the vault export.");
            }
            VaultService.decrypt(item.password());
            VaultService.decrypt(item.notes());
        }
    }
    /** Checks the full authenticated snapshot before issuing any DELETE statement. */
    private static CredentialTransferFile verifiedFile(String text) {
        String payload = Json.deserialize(text, String.class, options);
        var file = Json.deserialize(VaultService.decryptExport(payload), CredentialTransferFile.class, options);
        validate(file);
        return file;
    }

    //  ● Construction
    /** Prevents instantiation. */
    private CredentialTransferService() {
    }

    //  ● File operations
    /** Returns the fixed demo transfer path. */
    public static Path getExportFilePath() {
        return SysConfig.appFolderPath().resolve("credential-export.json");
    }
    /** Reads both tables in one snapshot and publishes only the completed file. */
    public static Path export(SqlStore store) throws SQLException, IOException {
        String payload;
        var file = new CredentialTransferFile();
        file.setCategories(new ArrayList<>());
        file.setCredentials(new ArrayList<>());
        try (var tx = store.beginTransactionContext()) {
            VaultService.checkVault(store, tx);
            for (var row : store.select(tx, "select Id, Name, DisplayOrder from Category order by DisplayOrder").rows()) {
                file.categories().add(createCategoryRow(row));
            }
            for (var row : store.select(tx, "select * from Credential order by Title").rows()) {
                file.credentials().add(createCredentialRow(row));
            }
            validate(file);
            payload = VaultService.encryptExport(Json.serialize(file, options));
            tx.commit();
        }
        Path path = getExportFilePath();
        Files.createDirectories(path.getParent());
        Path temporary = Files.createTempFile(path.getParent(), "vault-", ".tmp");
        try {
            Files.writeString(temporary, Json.serialize(payload, options));
            return Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
    /** Replaces both tables in one transaction after the caller confirms the operation. */
    public static int importCredentials(SqlStore store) throws SQLException, IOException {
        String text = Files.readString(getExportFilePath());
        try (var tx = store.beginTransactionContext()) {
            VaultService.checkVault(store, tx);
            var file = verifiedFile(text);
            store.execSql(tx, "delete from Credential");
            store.execSql(tx, "delete from Category");
            for (var category : file.categories()) {
                insertCategory(store, tx, category);
            }
            for (var item : file.credentials()) {
                insertCredential(store, tx, item);
            }
            tx.commit();
            return file.credentials().size();
        }
    }
}
