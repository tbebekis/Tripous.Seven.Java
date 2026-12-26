/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package todo.data;

import java.sql.SQLException;

import tripous.ExecTime;
import tripous.Sys;
import tripous.data.DataModule;
import tripous.data.DataRowState;
import tripous.data.Db;
import tripous.data.SqlParams;
import tripous.data.TransactionEventArgs;
import tripous.data.TransactionStage;
import tripous.data.TripousBusinessException;

/** Protects the meaning of statuses already assigned to tasks. */
public class TodoStatusDataModule extends DataModule {
    //  ● Status rules
    /** Locks the same status in both save paths before checking its completion flag. */
    static boolean lockStatus(TransactionEventArgs args, Object id) throws SQLException {
        var provider = Db.getDefaultConnectionInfo().getSqlProvider();
        var status = args.store().selectResults(args.transaction(), provider.selectForUpdateSql("TodoStatus", "Id"),
                new SqlParams().add("Id", id));
        if (status == null) {
            throw new TripousBusinessException("The selected status no longer exists.");
        }
        return Sys.toBoolean(status.get("IsDone"));
    }
    /** Starts new statuses as unfinished. */
    @Override
    protected void setDefaultValues() throws SQLException {
        super.setDefaultValues();
        if (currentRow().isNull("IsDone")) {
            currentRow().set("IsDone", 0);
        }
    }
    /** Allows renames and reordering even when tasks use this status. */
    @Override
    protected void tableSetTransactionStageCommit(TransactionEventArgs args) throws SQLException {
        super.tableSetTransactionStageCommit(args);
        if (args.stage() != TransactionStage.Post || args.execTime() != ExecTime.Before) {
            return;
        }
        var row = currentRow();
        if (row.state() == DataRowState.Modified
                && lockStatus(args, row.get("Id")) != Sys.toBoolean(row.get("IsDone"))) {
            var count = (Number) args.store().selectResult(args.transaction(),
                    "select count(*) from TodoTask where TodoStatusId = :Id", 0, new SqlParams().add("Id", row.get("Id")));
            if (count.longValue() > 0) {
                throw new TripousBusinessException("Cannot change Is Done while tasks use this status.");
            }
        }
    }
}
