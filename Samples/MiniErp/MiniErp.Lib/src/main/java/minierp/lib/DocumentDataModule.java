/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Objects;

import minierp.common.TradeStatus;
import tripous.ExecTime;
import tripous.Strings;
import tripous.Sys;
import tripous.data.*;

/** Provides the shared draft lifecycle and transactional posting for Mini ERP documents. */
public abstract class DocumentDataModule extends DataModule {
    private String resolvedDocumentTypeId;

    //  ● Stored documents
    /** Checks whether the stored document is a draft of this module's type. */
    private boolean isStoredDraft(Object rowId) throws SQLException {
        return hasStoredStatus(rowId, TradeStatus.Draft.value());
    }
    /** Builds a locking query using the provider selected for this module. */
    private String lockingSql(String table, String key) {
        return Db.getConnectionInfo(moduleDef().connectionName()).getSqlProvider().selectForUpdateSql(table, key);
    }
    /** Resolves the final number series of an active document type. */
    private String nextPostingCode(SqlTransactionContext transaction, DataRow documentType) throws SQLException {
        String table = DbConfig.sysNumberSeriesTableName();
        var params = new SqlParams().add("Id", documentType.get("NumberSeriesId"));
        String series = (String) store().selectResult(transaction, "select Code from " + table + " where Id=:Id", null, params);
        if (Strings.isBlank(series)) {
            throw new IllegalStateException("The document type has no available number series.");
        }
        var provider = new CodeProviderDef();
        provider.setName(series);
        return getNextCodeLocked(transaction, provider);
    }

    //  ● Construction
    /** Creates the base for a concrete document module. */
    protected DocumentDataModule() {
    }

    //  ● Document identity
    /** Returns the document type handled by this module. */
    protected abstract String draftDocumentTypeId() throws SQLException;
    /** Returns the name of the lifecycle status column. */
    protected abstract String statusFieldName();
    /** Resolves the installed document type once per module instance. */
    protected final String resolveDocumentTypeId(String code) throws SQLException {
        if (resolvedDocumentTypeId == null) {
            var params = new SqlParams().add("Code", code);
            var id = store().selectResult("select Id from DocumentType where Code=:Code", null, params);
            if (id == null) {
                throw new IllegalStateException("Document type '" + code + "' is unavailable.");
            }
            resolvedDocumentTypeId = id.toString();
        }
        return resolvedDocumentTypeId;
    }
    /** Returns the current status or None when no status is available. */
    public final TradeStatus status() {
        var row = currentRow();
        var value = row == null ? null : (Number) row.get(statusFieldName());
        return value == null ? TradeStatus.None : TradeStatus.fromValue(value.intValue());
    }
    /** Reports whether the current document is posted. */
    public final boolean isPosted() {
        return status() == TradeStatus.Posted;
    }
    /** Checks the stored document type and status together. */
    protected final boolean hasStoredStatus(Object rowId, int status) throws SQLException {
        String table = itemTable().name();
        String key = itemTable().keyField();
        String field = statusFieldName();
        DataTableDef.validateIdentifier(table);
        DataTableDef.validateIdentifier(key);
        DataTableDef.validateIdentifier(field);
        String sql = "select count(*) from " + table + " where " + key
                + "=:Id and DocumentTypeId=:DocumentTypeId and " + field + "=:Status";
        var params = new SqlParams().add("Id", rowId).add("DocumentTypeId", draftDocumentTypeId()).add("Status", status);
        return ((Number) store().selectResult(sql, 0, params)).intValue() == 1;
    }

    //  ● Draft lifecycle
    /** Starts a new document in the draft state of its configured type. */
    @Override
    protected void setDefaultValues() throws SQLException {
        super.setDefaultValues();
        currentRow().set("DocumentTypeId", draftDocumentTypeId());
        currentRow().set(statusFieldName(), TradeStatus.Draft.value());
    }
    /** Allows drafts and inspection of posted, completed and cancelled documents. */
    protected boolean canOpenDocument(Object rowId) throws SQLException {
        return isStoredDraft(rowId) || hasStoredStatus(rowId, TradeStatus.Posted.value())
                || hasStoredStatus(rowId, TradeStatus.Completed.value())
                || hasStoredStatus(rowId, TradeStatus.Cancelled.value());
    }
    /** Opens a document only when it belongs to this module. */
    @Override
    public boolean edit(Object rowId) throws SQLException {
        checkCanEdit(rowId);
        return canOpenDocument(rowId) && super.edit(rowId);
    }
    /** Restricts deletion to a stored draft of this type. */
    @Override
    public void checkCanDelete(Object rowId) throws SQLException {
        super.checkCanDelete(rowId);
        if (!isStoredDraft(rowId)) {
            throw new IllegalStateException("Only a draft of this document type can be deleted here.");
        }
    }
    /** Validates both the edited document and the stored draft before saving. */
    @Override
    public void checkCanCommit(boolean reselect) throws SQLException {
        super.checkCanCommit(reselect);
        var row = currentRow();
        if (row == null || !Objects.equals(row.get("DocumentTypeId"), draftDocumentTypeId())
                || status() != TradeStatus.Draft || (row.state() != DataRowState.Added && !isStoredDraft(id()))) {
            throw new IllegalStateException("Only a draft of this document type can be saved here.");
        }
    }

    //  ● Transaction checks
    /** Locks a row by its primary identifier in the caller's transaction. */
    protected final DataRow lockRow(SqlTransactionContext transaction, String table, Object id) throws SQLException {
        return store().selectResults(transaction, lockingSql(table, "Id"), new SqlParams().add("Id", id));
    }
    /** Locks a draft without comparing an in-memory version. */
    protected final void lockStoredDraft(SqlTransactionContext transaction, Object rowId) throws SQLException {
        lockStoredDraft(transaction, rowId, null);
    }
    /** Rejects a locked, cancelled, reclassified or concurrently modified draft. */
    protected final void lockStoredDraft(SqlTransactionContext transaction, Object rowId, DataRow original) throws SQLException {
        String key = itemTable().keyField();
        var stored = store().selectResults(transaction, lockingSql(itemTable().name(), key),
                new SqlParams().add(key, rowId));
        if (stored == null || !Objects.equals(stored.get("DocumentTypeId"), draftDocumentTypeId())
                || !(stored.get(statusFieldName()) instanceof Number value) || value.intValue() != TradeStatus.Draft.value()
                || (stored.containsColumn("IsLocked") && Sys.toBoolean(stored.get("IsLocked")))
                || (stored.containsColumn("IsCancelled") && Sys.toBoolean(stored.get("IsCancelled")))) {
            throw new IllegalStateException("The document is no longer an unlocked draft.");
        }
        if (original != null && original.containsColumn("ModifiedAt")) {
            var previous = original.getOriginal(original.table().findColumn("ModifiedAt"));
            if (!Objects.equals(previous, stored.get("ModifiedAt"))) {
                throw new IllegalStateException("The document has changed. Reload it and try again.");
            }
        }
    }
    /** Rechecks an existing draft in the transaction that saves it. */
    @Override
    protected void tableSetTransactionStageCommit(TransactionEventArgs args) throws SQLException {
        super.tableSetTransactionStageCommit(args);
        if (args.stage() == TransactionStage.Post && args.execTime() == ExecTime.Before) {
            var row = currentRow();
            if (row != null && row.state() != DataRowState.Added) {
                lockStoredDraft(args.transaction(), id(), row);
            }
        }
    }
    /** Rechecks the draft in the transaction that deletes it. */
    @Override
    protected void tableSetTransactionStageDelete(TransactionEventArgs args) throws SQLException {
        super.tableSetTransactionStageDelete(args);
        if (args.stage() == TransactionStage.Post && args.execTime() == ExecTime.Before) {
            lockStoredDraft(args.transaction(), args.rowId());
        }
    }

    //  ● Posting
    /** Checks document-specific prerequisites before posting starts. */
    protected void checkCanPost() throws SQLException {
    }
    /** Stores the final code, status and posting audit values in the active transaction. */
    protected void markPosted(SqlTransactionContext transaction, Object documentId, String code) throws SQLException {
        String table = itemTable().name();
        String field = statusFieldName();
        DataTableDef.validateIdentifier(table);
        DataTableDef.validateIdentifier(field);
        String sql = """
                update %s
                set Code=:Code, %s=:Status, IsLocked=1, PostingDate=:Date,
                    PostedAt=:Now, PostedBy=:User, ModifiedAt=:Now, ModifiedBy=:User
                where Id=:Id
                """.formatted(table, field);
        store().execSql(transaction, sql, new SqlParams().add("Id", documentId).add("Code", code)
                .add("Status", TradeStatus.Posted.value()).add("Date", LocalDate.now())
                .add("Now", LocalDateTime.now(ZoneOffset.UTC)).add("User", currentUserId()));
    }
    /** Applies document-specific effects before committing the posting transaction. */
    protected void onDocumentPosted(SqlTransactionContext transaction, String code, DataRow documentType) throws SQLException {
    }
    /** Posts an unchanged saved draft and returns its final code after a successful commit. */
    public final String post() throws SQLException {
        if (state() != DataMode.Edit || status() != TradeStatus.Draft || hasChanges()) {
            throw new IllegalStateException("Save or cancel the draft changes before posting.");
        }
        if (userContext() == null || userContext().currentUser() == null || !userContext().currentUser().isActive()
                || Strings.isBlank(currentUserId())) {
            throw new IllegalStateException("An active user is required to post a document.");
        }
        checkCanPost();
        Object documentId = id();
        String code;
        try (var transaction = store().beginTransactionContext()) {
            lockStoredDraft(transaction, documentId, currentRow());
            var type = store().selectResults(transaction, "select * from DocumentType where Id=:Id",
                    new SqlParams().add("Id", currentRow().get("DocumentTypeId")));
            if (type == null || !Sys.toBoolean(type.get("IsActive"))) {
                throw new IllegalStateException("The document type is unavailable.");
            }
            code = nextPostingCode(transaction, type);
            markPosted(transaction, documentId, code);
            onDocumentPosted(transaction, code, type);
            transaction.commit();
        }
        tableSet.processEmpty();
        setState(DataMode.None);
        return code;
    }
}
