/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package todo.data;

import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import tripous.ExecTime;
import tripous.data.Config;
import tripous.data.DataModule;
import tripous.data.DataRowState;
import tripous.data.TransactionEventArgs;
import tripous.data.TransactionStage;

/** Supplies task defaults and maintains UTC timestamps. */
public class ToDoDataModule extends DataModule {
    //  ● Item lifecycle
    /** Starts new tasks with the Open status and the configured priority. */
    @Override
    protected void setDefaultValues() throws SQLException {
        super.setDefaultValues();
        var row = currentRow();
        if (row.isNull("TodoStatusId")) {
            row.set("TodoStatusId", 1);
        }
        if (row.isNull("Priority")) {
            row.set("Priority", Integer.valueOf(Config.getValue("ToDo.DefaultPriority", userContext(), store())));
        }
    }
    /** Reuses the creation time assigned by the standard audit hook. */
    @Override
    protected void setAuditValues() throws SQLException {
        super.setAuditValues();
        var row = currentRow();
        if (row != null && row.state() == DataRowState.Added) {
            row.set("UpdatedAt", row.get("CreatedAt"));
        }
    }
    /** Preserves the first completion time until the task reopens. */
    @Override
    protected void tableSetTransactionStageCommit(TransactionEventArgs args) throws SQLException {
        super.tableSetTransactionStageCommit(args);
        if (args.stage() != TransactionStage.Post || args.execTime() != ExecTime.Before) {
            return;
        }
        var row = currentRow();
        if (row.state() == DataRowState.Modified) {
            row.set("UpdatedAt", LocalDateTime.now(ZoneOffset.UTC));
        } else if (row.state() != DataRowState.Added) {
            return;
        }
        if (!TodoStatusDataModule.lockStatus(args, row.get("TodoStatusId"))) {
            row.set("CompletedAt", null);
        } else if (row.isNull("CompletedAt")) {
            row.set("CompletedAt", row.get("UpdatedAt"));
        }
    }
}
