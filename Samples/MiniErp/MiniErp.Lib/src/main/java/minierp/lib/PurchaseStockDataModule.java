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

/** Adds stock posting to purchase deliveries and returns. */
public abstract class PurchaseStockDataModule extends PurchaseDataModule {
    //  ● Construction
    /** Creates a purchase document with warehouse support. */
    protected PurchaseStockDataModule() {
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
