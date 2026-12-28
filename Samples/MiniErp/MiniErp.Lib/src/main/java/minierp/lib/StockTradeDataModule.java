/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.Consumer;

import minierp.common.StockTradeOperation;
import minierp.common.TradeStatus;
import minierp.common.TradeType;
import tripous.Strings;
import tripous.Sys;
import tripous.TripousRuntimeException;
import tripous.data.*;

/** Maintains warehouse receipts, issues and internal transfers. */
public final class StockTradeDataModule extends DocumentDataModule {
    private final Consumer<DataTableEvent> lineListener = this::linesChanged;
    private MemTable tblLines;
    private boolean updatingLine;

    //  ● Warehouses
    /** Treats missing and unknown operation codes as an incomplete selection. */
    private StockTradeOperation operation() {
        if (currentRow().get("OperationTypeId") instanceof Number code) {
            for (var item : StockTradeOperation.values()) {
                if (item.value() == code.intValue()) {
                    return item;
                }
            }
        }
        return StockTradeOperation.None;
    }
    /** Returns the line warehouse or the default supplied by the header. */
    private String sourceWarehouse(DataRow line) {
        return (String) (line.isNull("WarehouseId") ? currentRow().get("WarehouseId") : line.get("WarehouseId"));
    }
    /** Requires a distinct destination only for transfers. */
    private boolean validDestination(String warehouse) {
        String destination = (String) currentRow().get("ToWarehouseId");
        return switch (operation()) {
            case Transfer -> destination != null && !destination.isEmpty() && !warehouse.equalsIgnoreCase(destination);
            case Receipt, Issue -> destination == null || destination.isEmpty();
            default -> false;
        };
    }
    /** Reversals retain the original product and unit snapshots. */
    private boolean isCancellation() {
        return currentRow() != null && !currentRow().isNull("CancelsStockTradeId");
    }

    //  ● Draft calculations
    /** Resolves the primary unit or an active alternative for this product. */
    private void loadProductUnit(DataRow line, boolean resetUnit) throws SQLException {
        if (line.isNull("ProductId")) {
            return;
        }
        var unit = store().selectResults("""
                select P.Code, P.Name, P.PrimaryUnitOfMeasureId, U.Id as UnitId, U.Name as UnitName, PU.Ratio
                from Product P
                join UnitOfMeasure U on U.Id=coalesce(:Unit, P.PrimaryUnitOfMeasureId)
                left join ProductUnitOfMeasure PU on PU.ProductId=P.Id and PU.UnitId=U.Id and PU.IsActive<>0
                where P.Id=:Product
                """, new SqlParams().add("Product", line.get("ProductId"))
                .add("Unit", resetUnit ? null : line.get("UnitOfMeasureId")));
        boolean primary = unit != null && unit.get("UnitId").equals(unit.get("PrimaryUnitOfMeasureId"));
        if (unit == null || (!primary && unit.isNull("Ratio"))) {
            throw new IllegalStateException("Select a valid unit of measure for the product.");
        }
        line.set("ProductCode", unit.get("Code"));
        line.set("ProductName", unit.get("Name"));
        line.set("UnitOfMeasureId", unit.get("UnitId"));
        line.set("UnitOfMeasureName", unit.get("UnitName"));
        line.set("UnitRatio", primary ? BigDecimal.ONE : new BigDecimal(unit.get("Ratio").toString()));
    }
    /** Rounds the primary quantity before multiplying it by the cost per primary unit. */
    private static void calculateLine(DataRow line) {
        var quantity = line.isNull("Quantity") ? BigDecimal.ZERO : (BigDecimal) line.get("Quantity");
        var ratio = line.isNull("UnitRatio") ? BigDecimal.ONE : (BigDecimal) line.get("UnitRatio");
        var cost = line.isNull("UnitCost") ? BigDecimal.ZERO : (BigDecimal) line.get("UnitCost");
        var primary = roundStockAmount(quantity.multiply(ratio));
        line.set("PrimaryQuantity", primary);
        line.set("CostAmount", roundStockAmount(primary.multiply(cost)));
    }
    /** Sums the costs of all remaining draft lines. */
    private void calculateTotal() {
        if (status() == TradeStatus.Draft) {
            var total = BigDecimal.ZERO;
            for (var line : tblLines.rows()) {
                if (!line.isNull("CostAmount")) {
                    total = total.add((BigDecimal) line.get("CostAmount"));
                }
            }
            currentRow().set("TotalCostAmount", roundStockAmount(total));
        }
    }
    /** Prevents snapshot writes from starting a second unit lookup. */
    private void updateLine(DataRow line, boolean loadUnit, boolean resetUnit) throws SQLException {
        updatingLine = true;
        try {
            if (loadUnit && !isCancellation()) {
                loadProductUnit(line, resetUnit);
            }
            calculateLine(line);
            calculateTotal();
        } finally {
            updatingLine = false;
        }
    }
    /** Calculates prefilled lines on attachment and refreshes the total after removals. */
    private void linesChanged(DataTableEvent args) {
        switch (args.kind()) {
            case RowAdded -> {
                if (!updatingLine && status() == TradeStatus.Draft) {
                    try {
                        updateLine(args.row(), true, false);
                    } catch (SQLException failure) {
                        throw new TripousRuntimeException(failure);
                    }
                }
            }
            case RowRemoved, RowsCleared -> calculateTotal();
            default -> { }
        }
    }

    //  ● Construction
    /** Creates a stock transaction module for the registry. */
    public StockTradeDataModule() {
    }

    //  ● Lifecycle
    /** Observes line membership for the lifetime of the module. */
    @Override
    public void initialize(ModuleDef definition) throws SQLException {
        super.initialize(definition);
        tblLines = getTable("StockTradeLine");
        tblLines.addTableListener(lineListener);
    }
    /** Releases the line subscription before closing the tables. */
    @Override
    public void close() {
        if (tblLines != null) {
            tblLines.removeTableListener(lineListener);
            tblLines = null;
        }
        super.close();
    }
    /** Returns the installed warehouse transaction type. */
    @Override
    protected String draftDocumentTypeId() throws SQLException {
        return resolveDocumentTypeId("STK-TRD");
    }
    /** Returns the stock transaction status column. */
    @Override
    protected String statusFieldName() {
        return "StatusId";
    }
    /** Starts a transfer from the first active main warehouse of the selected company. */
    @Override
    protected void setDefaultValues() throws SQLException {
        super.setDefaultValues();
        var row = currentRow();
        row.set("TradeTypeId", TradeType.Warehouse.value());
        row.set("OperationTypeId", StockTradeOperation.Transfer.value());
        row.set("DocumentDate", LocalDate.now());
        String companyId = userContext() == null ? null : userContext().companyId();
        row.set("WarehouseId", store().selectResult("""
                select Id from Warehouse where CompanyId=:CompanyId and IsActive<>0
                order by case when WarehouseTypeId=:MainType then 0 else 1 end, Code, Id
                """, null, new SqlParams().add("CompanyId", Strings.isBlank(companyId) ? SystemSchema.DEFAULT_COMPANY_ID : companyId)
                .add("MainType", WarehouseType.Main.value())));
    }

    //  ● Editing
    /** Requires the operation and its warehouses before adding a stock line. */
    @Override
    public boolean canAddDetailLine(MemTable tblDetail) {
        if (!super.canAddDetailLine(tblDetail)) {
            return false;
        }
        if (!"StockTradeLine".equals(tblDetail.name())) {
            return true;
        }
        String warehouse = (String) currentRow().get("WarehouseId");
        return warehouse != null && !warehouse.isEmpty() && validDestination(warehouse);
    }
    /** Recalculates a restored JSON draft after any specified field change. */
    @Override
    protected void recalculateDraft(DataRow changedRow, String fieldName) {
        for (var line : tblLines.rows()) {
            calculateLine(line);
        }
        calculateTotal();
    }
    /** Resets the unit on product selection and recalculates attached draft lines. */
    @Override
    protected void columnChanged(MemTable tbl, DataTableEvent args) throws SQLException {
        super.columnChanged(tbl, args);
        var row = args.row();
        if (updatingLine || tbl != tblLines || row == null || row.state() == DataRowState.Detached
                || row.state() == DataRowState.Deleted || status() != TradeStatus.Draft) {
            return;
        }
        boolean product = false;
        boolean unit = false;
        boolean amounts = false;
        for (var change : args.columnChanges()) {
            switch (change.column().name()) {
                case "ProductId" -> product = true;
                case "UnitOfMeasureId" -> unit = true;
                case "Quantity", "UnitCost" -> amounts = true;
                default -> { }
            }
        }
        if (product || unit || amounts) {
            updateLine(row, product || unit, product);
        }
    }
    /** Revalidates unit conversions and warehouse rules before writing each draft. */
    @Override
    protected void committing(boolean reselect) throws SQLException {
        super.committing(reselect);
        String warehouse = (String) currentRow().get("WarehouseId");
        if (warehouse == null || warehouse.isEmpty() || operation() == StockTradeOperation.None) {
            throw new IllegalStateException("Select a stock operation and warehouse.");
        }
        if (!validDestination(warehouse)) {
            throw new IllegalStateException("A transfer requires a distinct destination warehouse, which is only used for transfers.");
        }
        var lines = tblLines.rows();
        if (lines.isEmpty()) {
            throw new IllegalStateException("Add at least one stock transaction line.");
        }
        updatingLine = true;
        try {
            int order = 0;
            for (var line : lines) {
                if (!isCancellation()) {
                    loadProductUnit(line, false);
                }
                calculateLine(line);
                String source = sourceWarehouse(line);
                if (line.isNull("ProductId") || line.isNull("UnitOfMeasureId")
                        || ((BigDecimal) line.get("PrimaryQuantity")).signum() <= 0
                        || line.isNull("UnitRatio") || ((BigDecimal) line.get("UnitRatio")).signum() <= 0
                        || line.isNull("UnitCost") || ((BigDecimal) line.get("UnitCost")).signum() < 0
                        || (operation() == StockTradeOperation.Transfer && !warehouse.equals(source))) {
                    throw new IllegalStateException("Each line requires a product, unit, positive quantity and a valid warehouse and cost.");
                }
                line.set("WarehouseId", source);
                line.set("DisplayOrder", ++order);
            }
            calculateTotal();
        } finally {
            updatingLine = false;
        }
    }

    //  ● Cancellations
    /** Reports whether the loaded document is an unchanged, unreversed original. */
    public boolean canCreateCancellation() {
        return isPosted() && !hasChanges() && !isCancellation()
                && !Sys.toBoolean(currentRow().get("IsCancelled")) && currentRow().isNull("CancelledByStockTradeId");
    }
    /** Returns the opposite stock operation. Transfers reverse their warehouses instead. */
    private static StockTradeOperation reverseOperation(StockTradeOperation original) {
        return switch (original) {
            case Receipt -> StockTradeOperation.Issue;
            case Issue -> StockTradeOperation.Receipt;
            case Transfer -> StockTradeOperation.Transfer;
            case None -> throw new IllegalStateException("The original transaction has no stock operation.");
        };
    }
    /** Reloads the posted document and returns an unsaved reversal owned by the caller. */
    public StockTradeDataModule createCancellation() throws SQLException {
        if (!canCreateCancellation()) {
            throw new IllegalStateException("Only a posted stock transaction can be cancelled.");
        }
        try (var source = (StockTradeDataModule) moduleDef().create(userContext())) {
            if (!source.edit(id()) || !source.canCreateCancellation()) {
                throw new IllegalStateException("The selected stock transaction can no longer be cancelled.");
            }
            var draft = (StockTradeDataModule) moduleDef().create(userContext());
            try {
                draft.insert();
                var row = draft.currentRow();
                var original = source.currentRow();
                boolean transfer = source.operation() == StockTradeOperation.Transfer;
                row.set("CancelsStockTradeId", source.id());
                row.set("CancelsStockTrade__Code", original.get("Code"));
                row.set("OperationTypeId", reverseOperation(source.operation()).value());
                row.set("WarehouseId", original.get(transfer ? "ToWarehouseId" : "WarehouseId"));
                row.set("ToWarehouseId", transfer ? original.get("WarehouseId") : null);
                row.set("Remarks", "Cancellation of " + original.get("Code"));
                var lines = new ArrayList<>(source.tblLines.rows());
                lines.sort(Comparator.comparingInt(line -> (int) line.get("DisplayOrder")));
                var fields = List.of("ProductId", "ProductCode", "ProductName", "UnitOfMeasureId", "UnitOfMeasureName",
                        "UnitRatio", "Quantity", "PrimaryQuantity", "UnitCost", "CostAmount", "Remarks");
                for (var originalLine : lines) {
                    var line = draft.tblLines.newRow();
                    for (String field : fields) {
                        line.set(field, originalLine.get(field));
                    }
                    line.set("WarehouseId", transfer ? row.get("WarehouseId") : originalLine.get("WarehouseId"));
                    line.set("SourceStockTradeLineId", originalLine.get("Id"));
                    draft.tblLines.addRow(line);
                }
                return draft;
            } catch (SQLException | RuntimeException error) {
                draft.close();
                throw error;
            }
        }
    }
    /** Compares the posted conversion, quantities and costs independently of JDBC decimal scale. */
    private static boolean sameAmounts(DataRow line, DataRow original) {
        for (String field : List.of("UnitRatio", "Quantity", "PrimaryQuantity", "UnitCost", "CostAmount")) {
            if (line.isNull(field) || original.isNull(field)
                    || ((BigDecimal) line.get(field)).compareTo(new BigDecimal(original.get(field).toString())) != 0) {
                return false;
            }
        }
        return true;
    }
    /** Locks the original and matches every cancellation line exactly once before moving stock. */
    private Object validateCancellation(SqlTransactionContext transaction) throws SQLException {
        var sourceId = currentRow().get("CancelsStockTradeId");
        var source = lockRow(transaction, "StockTrade", sourceId);
        if (source == null || ((Number) source.get("StatusId")).intValue() != TradeStatus.Posted.value()
                || Sys.toBoolean(source.get("IsCancelled")) || !source.isNull("CancelsStockTradeId")
                || !source.isNull("CancelledByStockTradeId")) {
            throw new IllegalStateException("The source stock transaction is not available for cancellation.");
        }
        var originalOperation = StockTradeOperation.fromValue(((Number) source.get("OperationTypeId")).intValue());
        boolean transfer = originalOperation == StockTradeOperation.Transfer;
        if (operation() != reverseOperation(originalOperation)
                || !Objects.equals(currentRow().get("WarehouseId"), source.get(transfer ? "ToWarehouseId" : "WarehouseId"))
                || !Objects.equals(currentRow().get("ToWarehouseId"), transfer ? source.get("WarehouseId") : null)) {
            throw new IllegalStateException("The cancellation must reverse the original operation and warehouses.");
        }
        try (var tblSource = store().select(transaction, "select * from StockTradeLine where StockTradeId=:Id",
                new SqlParams().add("Id", sourceId))) {
            var originals = new TreeMap<String, DataRow>(String.CASE_INSENSITIVE_ORDER);
            for (var original : tblSource.rows()) {
                if (originals.put((String) original.get("Id"), original) != null) {
                    throw new IllegalStateException("Duplicate original stock line.");
                }
            }
            for (var line : tblLines.rows()) {
                String key = (String) line.get("SourceStockTradeLineId");
                var original = key == null ? null : originals.remove(key);
                if (original == null || !Objects.equals(line.get("WarehouseId"),
                        transfer ? source.get("ToWarehouseId") : original.get("WarehouseId"))
                        || !Objects.equals(line.get("ProductId"), original.get("ProductId"))
                        || !Objects.equals(line.get("UnitOfMeasureId"), original.get("UnitOfMeasureId"))
                        || !sameAmounts(line, original)) {
                    throw new IllegalStateException("Cancellation lines must preserve the original products, quantities and costs.");
                }
            }
            if (!originals.isEmpty()) {
                throw new IllegalStateException("The cancellation must contain all original stock lines.");
            }
        }
        return sourceId;
    }
    /** Links the locked original to its posted reversal in the same transaction. */
    private void markCancelled(SqlTransactionContext transaction, Object sourceId) throws SQLException {
        store().execSql(transaction, """
                update StockTrade set StatusId=:Status, IsCancelled=1, CancelledByStockTradeId=:CancellationId,
                    CancelledAt=:Now, CancelledBy=:User where Id=:Id
                """, new SqlParams().add("Status", TradeStatus.Cancelled.value()).add("CancellationId", id())
                .add("Now", LocalDateTime.now(ZoneOffset.UTC)).add("User", currentUserId()).add("Id", sourceId));
    }

    //  ● Posting
    /** Requires at least one saved line before posting. */
    @Override
    protected void checkCanPost() throws SQLException {
        super.checkCanPost();
        if (tblLines.rows().isEmpty()) {
            throw new IllegalStateException("Add at least one stock transaction line.");
        }
    }
    /** Locks warehouses in a consistent order before acquiring individual product balances. */
    @Override
    protected void onDocumentPosted(SqlTransactionContext transaction, String code, DataRow documentType) throws SQLException {
        var sourceId = isCancellation() ? validateCancellation(transaction) : null;
        var lines = new ArrayList<>(tblLines.rows());
        lines.sort(Comparator.comparing((DataRow line) -> (String) line.get("ProductId")).thenComparing(this::sourceWarehouse));
        String destination = (String) currentRow().get("ToWarehouseId");
        var warehouses = new TreeMap<String, DataRow>(String.CASE_INSENSITIVE_ORDER);
        for (var line : lines) {
            warehouses.put(sourceWarehouse(line), null);
        }
        if (destination != null) {
            warehouses.put(destination, null);
        }
        for (var entry : warehouses.entrySet()) {
            var warehouse = lockRow(transaction, "Warehouse", entry.getKey());
            if (warehouse == null) {
                throw new IllegalStateException("A stock transaction warehouse does not exist.");
            }
            entry.setValue(warehouse);
        }

        var operation = operation();
        if (operation == StockTradeOperation.None) {
            throw new IllegalStateException("Select a stock operation and warehouse.");
        }
        var date = (LocalDate) currentRow().get("DocumentDate");
        var total = BigDecimal.ZERO;
        for (var line : lines) {
            String source = sourceWarehouse(line);
            var product = line.get("ProductId");
            var balance = lockStockBalance(transaction, product, source);
            var quantity = (BigDecimal) line.get("PrimaryQuantity");
            boolean receipt = operation == StockTradeOperation.Receipt;
            var unitCost = sourceId != null || receipt ? (BigDecimal) line.get("UnitCost")
                    : balance == null ? BigDecimal.ZERO : new BigDecimal(balance.get("AverageUnitCost").toString());
            var cost = roundStockAmount(quantity.multiply(unitCost));
            applyStockMovement(transaction, code, line, warehouses.get(source), balance, receipt ? 1 : -1,
                    quantity, unitCost, cost, date, true);
            if (operation == StockTradeOperation.Transfer) {
                var target = lockStockBalance(transaction, product, destination);
                applyStockMovement(transaction, code, line, warehouses.get(destination), target, 1,
                        quantity, unitCost, cost, date, true);
            }
            store().execSql(transaction, "update StockTradeLine set UnitCost=:UnitCost, CostAmount=:Cost where Id=:Id",
                    new SqlParams().add("UnitCost", unitCost).add("Cost", cost).add("Id", line.get("Id")));
            total = total.add(cost);
        }
        store().execSql(transaction, "update StockTrade set TotalCostAmount=:Total where Id=:Id",
                new SqlParams().add("Total", roundStockAmount(total)).add("Id", id()));
        if (sourceId != null) {
            markCancelled(transaction, sourceId);
        }
    }
}
