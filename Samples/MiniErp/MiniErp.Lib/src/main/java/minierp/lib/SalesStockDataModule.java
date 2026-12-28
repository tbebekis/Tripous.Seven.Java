/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.sql.SQLException;

import tripous.data.DataRow;
import tripous.data.SqlTransactionContext;

/** Adds stock posting to sales deliveries and returns. */
public abstract class SalesStockDataModule extends SalesDataModule {
    //  ● Construction
    /** Creates a sales document with warehouse support. */
    protected SalesStockDataModule() {
    }

    //  ● Stock posting
    /** Enables warehouse validation for stock movements. */
    @Override
    final boolean isStockDocument() {
        return true;
    }
    /** Posts stock in the transaction used for all other document effects. */
    @Override
    protected void onDocumentPosted(SqlTransactionContext transaction, String code, DataRow documentType) throws SQLException {
        super.onDocumentPosted(transaction, code, documentType);
        postStockMovements(transaction, code, documentType);
    }
}
