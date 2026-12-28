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
import java.util.TreeSet;
import java.util.function.Consumer;

import minierp.common.TradeStatus;
import minierp.common.TradeType;
import tripous.TripousRuntimeException;
import tripous.data.*;

/** Records physical counts in primary units against the inventory captured in each draft. */
public final class StockCountDataModule extends DocumentDataModule {
    private final Consumer<DataTableEvent> lineListener = this::linesChanged;
    private MemTable tblLines;

    //  ● Inventory snapshots
    /** Calculates signed differences after rounding the quantity to stock precision. */
    private static void calculateDifference(DataRow line) {
        var counted = (BigDecimal) line.get("CountedQuantity");
        var system = (BigDecimal) line.get("SystemQuantity");
        var cost = (BigDecimal) line.get("UnitCost");
        if (counted == null || system == null || cost == null) {
            throw new IllegalStateException("A count requires system and counted quantities and a unit cost.");
        }
        var difference = roundStockAmount(counted.subtract(system));
        line.set("DifferenceQuantity", difference);
        line.set("DifferenceCostAmount", roundStockAmount(difference.multiply(cost)));
    }
    /** Captures the selected product and the current balance of the selected warehouse. */
    private void loadStockSnapshot(DataRow line) throws SQLException {
        if (line.isNull("ProductId")) {
            return;
        }
        var stock = store().selectResults("""
                select P.Code, P.Name, P.PrimaryUnitOfMeasureId,
                       coalesce(B.PrimaryQuantity, 0) as PrimaryQuantity, coalesce(B.AverageUnitCost, 0) as AverageUnitCost
                from Product P
                left join StockBalance B on B.ProductId=P.Id and B.WarehouseId=:WarehouseId
                where P.Id=:ProductId
                """, new SqlParams().add("WarehouseId", currentRow().get("WarehouseId")).add("ProductId", line.get("ProductId")));
        if (stock == null) {
            throw new IllegalStateException("The selected product does not exist.");
        }
        line.set("ProductCode", stock.get("Code"));
        line.set("ProductName", stock.get("Name"));
        line.set("UnitOfMeasureId", stock.get("PrimaryUnitOfMeasureId"));
        line.set("SystemQuantity", new BigDecimal(stock.get("PrimaryQuantity").toString()));
        line.set("UnitCost", new BigDecimal(stock.get("AverageUnitCost").toString()));
        calculateDifference(line);
    }
    /** Initializes a missing remote snapshot without replacing one already supplied. */
    private void ensureStockSnapshot(DataRow line) throws SQLException {
        if (line.isNull("UnitOfMeasureId") && !currentRow().isNull("WarehouseId")) {
            loadStockSnapshot(line);
        }
    }
    /** Verifies the current product unit on save and again inside the posting transaction. */
    private Object requirePrimaryUnitName(DataRow line, SqlTransactionContext transaction) throws SQLException {
        String sql = """
                select U.Name from Product P join UnitOfMeasure U on U.Id=P.PrimaryUnitOfMeasureId
                where P.Id=:ProductId and U.Id=:UnitId
                """;
        var params = new SqlParams().add("ProductId", line.get("ProductId")).add("UnitId", line.get("UnitOfMeasureId"));
        var name = transaction == null ? store().selectResult(sql, null, params)
                : store().selectResult(transaction, sql, null, params);
        if (name == null) {
            throw new IllegalStateException("Line " + (tblLines.rows().indexOf(line) + 1)
                    + ": Enter the count in the product's primary unit.");
        }
        return name;
    }
    /** Captures a product already selected before a new row was attached. */
    private void linesChanged(DataTableEvent args) {
        if (args.kind() == DataTableEvent.Kind.RowAdded && status() == TradeStatus.Draft) {
            try {
                loadStockSnapshot(args.row());
            } catch (SQLException failure) {
                throw new TripousRuntimeException(failure);
            }
        }
    }

    //  ● Construction
    /** Creates a stock count module for the registry. */
    public StockCountDataModule() {
    }

    //  ● Lifecycle
    /** Observes new lines throughout the module's lifetime. */
    @Override
    public void initialize(ModuleDef definition) throws SQLException {
        super.initialize(definition);
        tblLines = getTable("StockCountLine");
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
    /** Resolves the installed inventory count document type. */
    @Override
    protected String draftDocumentTypeId() throws SQLException {
        return resolveDocumentTypeId("STK-CNT");
    }
    /** Returns the count status field. */
    @Override
    protected String statusFieldName() {
        return "StatusId";
    }
    /** Defaults the count date and the default company's first active main warehouse. */
    @Override
    protected void setDefaultValues() throws SQLException {
        super.setDefaultValues();
        currentRow().set("TradeTypeId", TradeType.Warehouse.value());
        currentRow().set("CountDate", LocalDate.now());
        currentRow().set("WarehouseId", store().selectResult("""
                select Id from Warehouse where CompanyId=:CompanyId and WarehouseTypeId=:Kind and IsActive<>0 order by Code
                """, null, new SqlParams().add("CompanyId", SystemSchema.DEFAULT_COMPANY_ID).add("Kind", WarehouseType.Main.value())));
    }

    //  ● Editing
    /** Requires a warehouse before entering counted products. */
    @Override
    public boolean canAddDetailLine(MemTable tblDetail) {
        return super.canAddDetailLine(tblDetail)
                && (!"StockCountLine".equals(tblDetail.name()) || !currentRow().isNull("WarehouseId"));
    }
    /** Refreshes snapshots on warehouse or product changes and differences on quantity or cost changes. */
    @Override
    protected void columnChanged(MemTable tbl, DataTableEvent args) throws SQLException {
        super.columnChanged(tbl, args);
        var row = args.row();
        if (status() != TradeStatus.Draft || (state() != DataMode.Insert && state() != DataMode.Edit)
                || row == null || row.state() == DataRowState.Detached || row.state() == DataRowState.Deleted) {
            return;
        }
        boolean amounts = false;
        for (var change : args.columnChanges()) {
            String field = change.column().name();
            if (tbl == itemTable() && field.equals("WarehouseId")) {
                for (var line : tblLines.rows()) {
                    loadStockSnapshot(line);
                }
                return;
            }
            if (tbl == tblLines) {
                if (field.equals("ProductId")) {
                    loadStockSnapshot(row);
                    return;
                }
                amounts |= field.equals("CountedQuantity") || field.equals("UnitCost");
            }
        }
        if (amounts) {
            calculateDifference(row);
        }
    }
    /** Recalculates a JSON draft using the captured quantities. */
    @Override
    protected void recalculateDraft(DataRow changedRow, String fieldName) throws SQLException {
        for (var line : tblLines.rows()) {
            ensureStockSnapshot(line);
            calculateDifference(line);
        }
    }
    /** Requires one count per product and preserves the captured stock on save. */
    @Override
    protected void committing(boolean reselect) throws SQLException {
        super.committing(reselect);
        var lines = tblLines.rows();
        if (lines.isEmpty() || currentRow().isNull("WarehouseId")) {
            throw new IllegalStateException("Select a warehouse and enter at least one counted product.");
        }
        var products = new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
        int order = 0;
        for (var line : lines) {
            ensureStockSnapshot(line);
            String product = (String) line.get("ProductId");
            if (product == null || product.isEmpty() || !products.add(product) || line.isNull("UnitOfMeasureId")
                    || line.isNull("CountedQuantity") || ((BigDecimal) line.get("CountedQuantity")).signum() < 0
                    || line.isNull("UnitCost") || ((BigDecimal) line.get("UnitCost")).signum() < 0) {
                throw new IllegalStateException("A count requires unique products in their primary unit and nonnegative quantities and costs.");
            }
            requirePrimaryUnitName(line, null);
            calculateDifference(line);
            line.set("DisplayOrder", ++order);
        }
    }

    //  ● Posting
    /** Records the final count code, status and modification audit fields. */
    @Override
    protected void markPosted(SqlTransactionContext transaction, Object documentId, String code) throws SQLException {
        store().execSql(transaction, """
                update StockCount set Code=:Code, StatusId=:Status, ModifiedAt=:Now, ModifiedBy=:User where Id=:Id
                """, new SqlParams().add("Id", documentId).add("Code", code).add("Status", TradeStatus.Posted.value())
                .add("Now", LocalDateTime.now(ZoneOffset.UTC)).add("User", currentUserId()));
    }
    /** Checks locked balances and posts only the differences at the count date. */
    @Override
    protected void onDocumentPosted(SqlTransactionContext transaction, String code, DataRow documentType) throws SQLException {
        var warehouseId = currentRow().get("WarehouseId");
        var warehouse = lockRow(transaction, "Warehouse", warehouseId);
        if (warehouse == null) {
            throw new IllegalStateException("The stock count warehouse does not exist.");
        }
        var date = (LocalDate) currentRow().get("CountDate");
        var lines = new ArrayList<>(tblLines.rows());
        lines.sort(Comparator.comparing(line -> (String) line.get("ProductId"), String.CASE_INSENSITIVE_ORDER));
        for (var line : lines) {
            var unitName = requirePrimaryUnitName(line, transaction);
            var balance = lockStockBalance(transaction, line.get("ProductId"), warehouseId);
            var quantity = balance == null ? BigDecimal.ZERO : new BigDecimal(balance.get("PrimaryQuantity").toString());
            var expected = (BigDecimal) line.get("SystemQuantity");
            if (quantity.compareTo(expected) != 0) {
                throw new IllegalStateException(line.get("ProductName") + ": Stock changed after the count was entered. Expected "
                        + expected + ", current " + quantity + ".");
            }
            var difference = roundStockAmount(((BigDecimal) line.get("CountedQuantity")).subtract(quantity));
            int direction = difference.signum();
            if (direction == 0) {
                continue;
            }
            var unitCost = direction > 0 ? (BigDecimal) line.get("UnitCost") : new BigDecimal(balance.get("AverageUnitCost").toString());
            var cost = roundStockAmount(difference.abs().multiply(unitCost));
            applyStockCountMovement(transaction, code, line, warehouse, balance, direction, difference.abs(), unitName, unitCost, cost, date);
            store().execSql(transaction, """
                    update StockCountLine set DifferenceQuantity=:Difference, UnitCost=:UnitCost, DifferenceCostAmount=:Cost
                    where Id=:Id
                    """, new SqlParams().add("Id", line.get("Id")).add("Difference", difference).add("UnitCost", unitCost)
                    .add("Cost", direction > 0 ? cost : cost.negate()));
        }
    }
}
