/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.lib;

import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;

import tripous.ExecTime;
import tripous.data.*;

/** Applies CRM defaults and enforces the customer ownership of activity contacts. */
public class AppDataModule extends DataModule {
    //  ● Ownership checks
    /** Reads the current owner under the provider's transaction lock. */
    private String contactOwner(TransactionEventArgs args, Object contactId) throws SQLException {
        var provider = Db.getConnectionInfo(moduleDef().connectionName()).getSqlProvider();
        String sql = provider.selectRowsForUpdateSql("Contact", "Id", List.of("CustomerId"), 1);
        return args.store().stringResult(args.transaction(), sql, null, new SqlParams().add("Key0", contactId));
    }
    /** Blocks moving a referenced contact even if its activities were never loaded. */
    private void checkContactMove(TransactionEventArgs args, DataRow row) throws SQLException {
        String owner = contactOwner(args, row.get("Id"));
        if (owner != null && !owner.equals(row.get("CustomerId"))) {
            var provider = Db.getConnectionInfo(moduleDef().connectionName()).getSqlProvider();
            String sql = provider.selectRowsForUpdateSql("Activity", "ContactId", List.of("Id"), 1);
            if (args.store().stringResult(args.transaction(), sql, null, new SqlParams().add("Key0", row.get("Id"))) != null) {
                throw new TripousBusinessException("A contact used by an activity cannot be moved to another customer.");
            }
        }
    }
    /** Checks the posted pair, including a contact added in the same customer transaction. */
    private void checkActivity(TransactionEventArgs args, DataRow row) throws SQLException {
        var saved = args.store().selectResults(args.transaction(),
                "select CustomerId, ContactId from Activity where Id = :Id", new SqlParams().add("Id", row.get("Id")));
        if (saved != null && !saved.isNull("ContactId")) {
            String owner = contactOwner(args, saved.get("ContactId"));
            if (owner == null || !owner.equals(saved.get("CustomerId"))) {
                throw new TripousBusinessException("The selected contact does not belong to the activity customer.");
            }
        }
    }

    //  ● Defaults
    /** Applies the same defaults to standalone and detail rows. */
    @Override
    protected void setDefaultValues() throws SQLException {
        super.setDefaultValues();
        setDefaultValues(itemTable(), currentRow());
    }
    /** Initializes flags, timestamps and the configured activity type. */
    @Override
    protected void setDefaultValues(MemTable tbl, DataRow row) throws SQLException {
        super.setDefaultValues(tbl, row);
        switch (tbl.name()) {
            case "Customer" -> {
                if (row.isNull("IsActive")) {
                    row.set("IsActive", 1);
                }
                if (row.isNull("CreatedAt")) {
                    row.set("CreatedAt", LocalDateTime.now());
                }
                row.set("UpdatedAt", LocalDateTime.now());
            }
            case "Contact" -> {
                if (row.isNull("IsPrimaryContact")) {
                    row.set("IsPrimaryContact", 0);
                }
            }
            case "Activity" -> {
                if (row.isNull("ActivityDate")) {
                    row.set("ActivityDate", LocalDateTime.now());
                }
                if (row.isNull("ActivityTypeId")) {
                    row.set("ActivityTypeId", Integer.valueOf(Config.getValue(AppSettings.DefaultActivityType, userContext(), store())));
                }
                if (row.isNull("IsClosed")) {
                    row.set("IsClosed", 0);
                }
            }
        }
    }

    //  ● Item events
    /** Clears the old contact key and both projected names when the customer changes. */
    @Override
    protected void columnChanged(MemTable tbl, DataTableEvent args) throws SQLException {
        super.columnChanged(tbl, args);
        if ("Activity".equals(tbl.name()) && args.columnChanges().stream()
                .anyMatch(change -> "CustomerId".equalsIgnoreCase(change.column().name()))) {
            var table = moduleDef().getTables().stream().filter(item -> "Activity".equals(item.name())).findFirst().orElseThrow();
            var mapper = new LocatorMapper();
            var plan = mapper.createPlan(DataRegistry.locators().get("Contact"), table, table.findField("ContactId"));
            mapper.apply(plan, null, args.row());
        }
    }
    /** Checks every affected row inside the posting transaction, including batch commits. */
    @Override
    protected void tableSetTransactionStageCommit(TransactionEventArgs args) throws SQLException {
        super.tableSetTransactionStageCommit(args);
        if (args.stage() != TransactionStage.Post) {
            return;
        }
        boolean before = args.execTime() == ExecTime.Before;
        var tbl = findTable(before ? "Contact" : "Activity");
        if (tbl != null) {
            for (var row : tbl.rows()) {
                if (before && row.state() == DataRowState.Modified) {
                    checkContactMove(args, row);
                } else if (!before && (row.state() == DataRowState.Added || row.state() == DataRowState.Modified)) {
                    checkActivity(args, row);
                }
            }
        }
    }
}
