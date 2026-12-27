/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package passwordmanager.data;

import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import passwordmanager.services.VaultService;
import tripous.ExecTime;
import tripous.data.DataModule;
import tripous.data.DataRow;
import tripous.data.DataRowState;
import tripous.data.TransactionEventArgs;
import tripous.data.TransactionStage;
import tripous.data.TripousBusinessException;

/** Exposes editable plaintext only in the open item and posts encrypted fields. */
public class CredentialDataModule extends DataModule {
    private DataRow posting;
    private Object password;
    private Object notes;

    //  ● Field conversion
    /** Validates both fields before changing either editor value. */
    private void decryptRow() {
        var row = currentRow();
        String plainPassword = VaultService.decrypt((String) row.get("Password"));
        String plainNotes = VaultService.decrypt((String) row.get("Notes"));
        row.set("Password", plainPassword);
        row.set("Notes", plainNotes);
        row.acceptChanges();
    }
    /** Keeps the original values until the SQL post finishes or rolls back. */
    private void encryptRow(DataRow row) {
        String encryptedPassword = VaultService.encrypt((String) row.get("Password"));
        String encryptedNotes = VaultService.encrypt((String) row.get("Notes"));
        posting = row;
        password = row.get("Password");
        notes = row.get("Notes");
        row.set("Password", encryptedPassword);
        row.set("Notes", encryptedNotes);
    }
    /** Restores the actual input without guessing its format from a prefix. */
    private void restoreRow() {
        if (posting != null) {
            var row = posting;
            posting = null;
            try {
                row.set("Password", password);
                row.set("Notes", notes);
            } finally {
                password = null;
                notes = null;
            }
        }
    }

    //  ● Item lifecycle
    /** Starts with the seeded Personal category. */
    @Override
    protected void setDefaultValues() throws SQLException {
        super.setDefaultValues();
        if (currentRow().isNull("CategoryId")) {
            currentRow().set("CategoryId", 1);
        }
    }
    /** Maintains the timestamp used by the list filter. */
    @Override
    protected void setAuditValues() throws SQLException {
        super.setAuditValues();
        var row = currentRow();
        if (row != null && row.state() == DataRowState.Added) {
            row.set("UpdatedAt", row.get("CreatedAt"));
        } else if (row != null && row.state() == DataRowState.Modified) {
            row.set("UpdatedAt", LocalDateTime.now(ZoneOffset.UTC));
        }
    }
    /** Opens the stored values for editing. */
    @Override
    protected void edited(Object id) throws SQLException {
        super.edited(id);
        decryptRow();
    }
    /** Covers ordinary saves and batch posts in the same transaction hook. */
    @Override
    protected void tableSetTransactionStageCommit(TransactionEventArgs args) throws SQLException {
        super.tableSetTransactionStageCommit(args);
        if (args.stage() == TransactionStage.Post && args.execTime() == ExecTime.Before) {
            VaultService.checkVault(args.store(), args.transaction());
            var row = currentRow();
            if (row.state() == DataRowState.Added || row.state() == DataRowState.Modified) {
                encryptRow(row);
            }
        } else if (args.stage() == TransactionStage.Post || args.stage() == TransactionStage.Rollback) {
            restoreRow();
        }
    }
    /** Rejects deletes from a stale or locked session before loading the target. */
    @Override
    protected void tableSetTransactionStageDelete(TransactionEventArgs args) throws SQLException {
        super.tableSetTransactionStageDelete(args);
        if (args.stage() == TransactionStage.Start && args.execTime() == ExecTime.After) {
            VaultService.checkVault(args.store(), args.transaction());
        }
    }
    /** A reselect replaces the in-memory values with fresh ciphertext. */
    @Override
    protected void committed(boolean reselect, Object id) throws SQLException {
        super.committed(reselect, id);
        if (reselect) {
            decryptRow();
        }
    }
    /** Prevents a list projection from bypassing the item encryption lifecycle. */
    @Override
    public void listSave() {
        throw new TripousBusinessException("Save credentials through the item form.");
    }
}
