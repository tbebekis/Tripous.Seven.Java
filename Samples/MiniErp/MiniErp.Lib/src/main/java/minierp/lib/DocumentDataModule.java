/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.UUID;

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

    //  ● Draft reconstruction
    /** Finds the unique live row targeted by a field change in the restored packet. */
    private DataRow changedDraftRow(MemTable tbl, String rowKey) {
        if (Strings.isBlank(rowKey)) {
            if (tbl == itemTable()) {
                return currentRow();
            }
            throw new IllegalArgumentException("A detail row key is required.");
        }
        DataRow result = null;
        for (var row : tbl.rows()) {
            if (row.state() != DataRowState.Deleted && rowKey.equalsIgnoreCase(Objects.toString(row.get(tbl.keyField()), ""))) {
                if (result != null) {
                    throw new IllegalStateException("Duplicate row key '" + rowKey + "' in '" + tbl.name() + "'.");
                }
                result = row;
            }
        }
        if (result == null) {
            throw new NoSuchElementException("Row '" + rowKey + "' was not found in '" + tbl.name() + "'.");
        }
        return result;
    }

    //  ● Inventory persistence
    /** Writes the movement and its resulting balance in the caller's posting transaction. */
    private void writeStockMovement(SqlTransactionContext transaction, String code, DataRow line, DataRow warehouse,
                                    DataRow balance, int direction, BigDecimal documentQuantity, BigDecimal primaryQuantity,
                                    Object unitName, BigDecimal unitRatio, BigDecimal unitCost, BigDecimal cost,
                                    LocalDate documentDate, LocalDate date, boolean rejectNegativeValue) throws SQLException {
        var productId = line.get("ProductId");
        var warehouseId = warehouse.get("Id");
        var currentQuantity = balance == null ? BigDecimal.ZERO : new BigDecimal(balance.get("PrimaryQuantity").toString());
        var currentCost = balance == null ? BigDecimal.ZERO : new BigDecimal(balance.get("TotalCostAmount").toString());
        var sign = BigDecimal.valueOf(direction);
        var quantity = roundStockAmount(currentQuantity.add(primaryQuantity.multiply(sign)));
        if (quantity.signum() < 0 && !Sys.toBoolean(warehouse.get("AllowNegativeStock"))) {
            throw new IllegalStateException("Stock quantity cannot become negative.");
        }
        var totalCost = roundStockAmount(currentCost.add(cost.multiply(sign)));
        if (rejectNegativeValue && quantity.signum() >= 0 && totalCost.signum() < 0) {
            throw new IllegalStateException("Stock value cannot become negative.");
        }
        if (quantity.signum() == 0) {
            totalCost = BigDecimal.ZERO;
        }
        String movementId = UUID.randomUUID().toString();
        store().execSql(transaction, """
                insert into StockMovement
                    (Id, TradeTypeId, ProductId, WarehouseId, MovementDate, Direction, Quantity, PrimaryQuantity,
                     UnitOfMeasureId, UnitOfMeasureName, UnitRatio, UnitCost, CostAmount, SourceModule, SourceTable, SourceId,
                     DocumentTypeId, DocumentCode, DocumentDate, CreatedAt, CreatedBy)
                values
                    (:Id, :TradeTypeId, :ProductId, :WarehouseId, :MovementDate, :Direction, :Quantity, :PrimaryQuantity,
                     :UnitId, :UnitName, :Ratio, :UnitCost, :Cost, :SourceModule, :SourceTable, :SourceId,
                     :DocumentTypeId, :DocumentCode, :DocumentDate, :CreatedAt, :CreatedBy)
                """, new SqlParams().add("Id", movementId).add("TradeTypeId", currentRow().get("TradeTypeId"))
                .add("ProductId", productId).add("WarehouseId", warehouseId).add("MovementDate", date)
                .add("Direction", direction).add("Quantity", documentQuantity).add("PrimaryQuantity", primaryQuantity)
                .add("UnitId", line.get("UnitOfMeasureId")).add("UnitName", unitName).add("Ratio", unitRatio)
                .add("UnitCost", unitCost).add("Cost", cost).add("SourceModule", moduleDef().name())
                .add("SourceTable", line.table().name()).add("SourceId", line.get("Id"))
                .add("DocumentTypeId", currentRow().get("DocumentTypeId")).add("DocumentCode", code)
                .add("DocumentDate", documentDate).add("CreatedAt", LocalDateTime.now(ZoneOffset.UTC))
                .add("CreatedBy", currentUserId()));

        var average = quantity.signum() == 0 ? BigDecimal.ZERO : totalCost.divide(quantity, 4, RoundingMode.HALF_UP);
        var values = new SqlParams().add("Quantity", quantity).add("TotalCost", totalCost)
                .add("AverageCost", average).add("Date", date).add("MovementId", movementId);
        if (balance == null) {
            store().execSql(transaction, """
                    insert into StockBalance
                        (Id, ProductId, WarehouseId, PrimaryQuantity, TotalCostAmount, AverageUnitCost, LastMovementDate, LastMovementId)
                    values (:Id, :ProductId, :WarehouseId, :Quantity, :TotalCost, :AverageCost, :Date, :MovementId)
                    """, values.add("Id", UUID.randomUUID().toString()).add("ProductId", productId).add("WarehouseId", warehouseId));
        } else {
            store().execSql(transaction, """
                    update StockBalance
                    set PrimaryQuantity=:Quantity, TotalCostAmount=:TotalCost, AverageUnitCost=:AverageCost,
                        LastMovementDate=:Date, LastMovementId=:MovementId
                    where Id=:Id
                    """, values.add("Id", balance.get("Id")));
        }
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

    //  ● Draft calculation
    /** Performs document-specific calculations after replaying an optional field change. */
    protected void recalculateDraft(DataRow changedRow, String fieldName) throws SQLException {
    }
    /** Restores and recalculates a working draft on a fresh module without saving it. */
    public final JsonDataModule jsonCalculate(JsonDataModule draft, String tableName, String fieldName, String rowKey)
            throws SQLException {
        validateJsonItemTree(draft);
        if (state() != DataMode.None || (draft.state() != DataMode.Insert.value() && draft.state() != DataMode.Edit.value())) {
            throw new IllegalArgumentException("A working draft for this document module is required.");
        }
        restoreJsonItemTree(draft);
        if (itemTable().rowCount() != 1 || currentRow() == null || status() != TradeStatus.Draft
                || !Objects.equals(currentRow().get("DocumentTypeId"), draftDocumentTypeId())) {
            throw new IllegalStateException("Only a draft of this document type can be recalculated.");
        }
        DataRow changedRow = null;
        if (!Strings.isBlank(tableName) || !Strings.isBlank(fieldName) || !Strings.isBlank(rowKey)) {
            if (Strings.isBlank(tableName) || Strings.isBlank(fieldName)) {
                throw new IllegalArgumentException("A table and field are required for a draft change.");
            }
            var tbl = getTable(tableName);
            var col = tbl.findColumn(fieldName);
            if (col == null) {
                throw new IllegalArgumentException("Field '" + fieldName + "' was not found in '" + tableName + "'.");
            }
            fieldName = col.name();
            changedRow = changedDraftRow(tbl, rowKey);
            columnChanged(tbl, new DataTableEvent(tbl, DataTableEvent.Kind.ColumnChanged, changedRow, col,
                    null, changedRow.get(col)));
        }
        recalculateDraft(changedRow, fieldName);
        return new JsonDataModule(this);
    }

    //  ● Inventory
    /** Rounds stock quantities and costs to four places, with ties away from zero. */
    protected static BigDecimal roundStockAmount(BigDecimal value) {
        return value.setScale(4, RoundingMode.HALF_UP);
    }
    /** Locks the product balance after the caller has locked the warehouse. */
    protected final DataRow lockStockBalance(SqlTransactionContext transaction, Object productId, Object warehouseId)
            throws SQLException {
        var key = new SqlParams().add("ProductId", productId).add("WarehouseId", warehouseId);
        var id = store().selectResult(transaction,
                "select Id from StockBalance where ProductId=:ProductId and WarehouseId=:WarehouseId", null, key);
        return id == null ? null : lockRow(transaction, "StockBalance", id);
    }
    /** Applies a document movement using the default stock value policy. */
    protected final void applyStockMovement(SqlTransactionContext transaction, String code, DataRow line,
            DataRow warehouse, DataRow balance, int direction, BigDecimal primaryQuantity, BigDecimal unitCost,
            BigDecimal cost, LocalDate documentDate) throws SQLException {
        applyStockMovement(transaction, code, line, warehouse, balance, direction, primaryQuantity, unitCost,
                cost, documentDate, false);
    }
    /** Applies a document movement in the line unit and updates the primary-unit balance. */
    protected final void applyStockMovement(SqlTransactionContext transaction, String code, DataRow line,
            DataRow warehouse, DataRow balance, int direction, BigDecimal primaryQuantity, BigDecimal unitCost,
            BigDecimal cost, LocalDate documentDate, boolean rejectNegativeValue) throws SQLException {
        writeStockMovement(transaction, code, line, warehouse, balance, direction, (BigDecimal) line.get("Quantity"),
                primaryQuantity, line.get("UnitOfMeasureName"), (BigDecimal) line.get("UnitRatio"), unitCost, cost,
                documentDate, LocalDate.now(), rejectNegativeValue);
    }
    /** Applies a count adjustment in the primary unit using the count date for both dates. */
    protected final void applyStockCountMovement(SqlTransactionContext transaction, String code, DataRow line,
            DataRow warehouse, DataRow balance, int direction, BigDecimal quantity, Object unitName,
            BigDecimal unitCost, BigDecimal cost, LocalDate countDate) throws SQLException {
        writeStockMovement(transaction, code, line, warehouse, balance, direction, quantity, quantity, unitName,
                BigDecimal.ONE, unitCost, cost, countDate, countDate, false);
    }
}
