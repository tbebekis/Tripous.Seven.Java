/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.sql.SQLException;
import java.util.EnumSet;
import java.util.Objects;
import java.util.function.Consumer;

/** Reads system log entries and appends single records independently of the current item. */
public class SysLogDataModule extends DataModule {
    //  ● Append preparation
    /** Relaxes text limits on private column copies before registration so the callback can supply full values. */
    private SqlParams createLogParams(Consumer<DataRow> fillRow) {
        try (var tbl = new DataTable()) {
            tbl.setName(itemTable().name());
            for (var col : itemTable().columns()) {
                var colCopy = col.copy();
                if (colCopy.maxLength() > 0) {
                    colCopy.setMaxLength(-1);
                }
                tbl.addColumn(colCopy);
            }
            var row = tbl.newRow();
            fillRow.accept(row);
            var params = new SqlParams();
            for (var col : itemTable().columns()) {
                Object value = row.get(col.name());
                int length = col.maxLength();
                if (length > 0 && value instanceof String text && text.length() > length) {
                    if (Character.isHighSurrogate(text.charAt(length - 1))) {
                        length--;
                    }
                    value = text.substring(0, length);
                }
                params.add(col.name(), value);
            }
            return params;
        }
    }

    //  ● Construction
    /** Creates an uninitialized log module for TypeStore. */
    public SysLogDataModule() {
    }

    //  ● Filters
    /** Allows ranges over fixed-width UTC timestamps stored as text. */
    @Override
    protected EnumSet<ConditionOp> getFilterConditionOps(DataFieldType dataType) {
        var operators = super.getFilterConditionOps(dataType);
        if (dataType == DataFieldType.String) {
            operators.add(ConditionOp.Between);
        }
        return operators;
    }

    //  ● Read-only operations
    /** Rejects ordinary item insertion. */
    @Override
    public void checkCanInsert() {
        throw new UnsupportedOperationException("System log entries are read-only.");
    }
    /** Rejects item deletion. */
    @Override
    public void checkCanDelete(Object rowId) {
        throw new UnsupportedOperationException("System log entries are read-only.");
    }
    /** Rejects writes through the item workflow. */
    @Override
    public void checkCanCommit(boolean reselect) {
        throw new UnsupportedOperationException("System log entries are read-only.");
    }
    /** Rejects changes made in the list. */
    @Override
    public void listSave() {
        throw new UnsupportedOperationException("System log entries are read-only.");
    }

    //  ● Log writing
    /** Fills a detached row before starting an independent transaction for the generated INSERT. */
    public void append(Consumer<DataRow> fillRow) throws SQLException {
        Objects.requireNonNull(fillRow, "fillRow");
        if (!isInitialized()) {
            throw new IllegalStateException("The data module must be initialized.");
        }
        var params = createLogParams(fillRow);
        var info = Db.getConnectionInfo(moduleDef().connectionName());
        var provider = info.getSqlProvider();
        // Direct execution keeps the log INSERT and any SQL failure out of SqlStore logging.
        try (var context = store().beginTransactionContext()) {
            try (var command = provider.createCommand(context, itemTable().sqls().insertRowSql(), params,
                    info.commandTimeoutSeconds())) {
                provider.executeUpdate(command);
            }
            context.commit();
        }
    }
}
