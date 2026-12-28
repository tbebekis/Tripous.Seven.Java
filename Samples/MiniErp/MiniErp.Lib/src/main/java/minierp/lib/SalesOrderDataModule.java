/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.sql.SQLException;

/** Maintains sales orders. */
public final class SalesOrderDataModule extends SalesDataModule {
    static final String documentTypeId = "44dc0c77-aea4-4559-b1c2-315399dcb4ca";
    static final String draftSeriesId = "b47ee15c-c4bf-4c62-9db0-00e7474c5f6c";
    static final String finalSeriesId = "8eec502d-4c8f-463c-b1eb-1b9cbb02edc5";
    static final String draftSeriesCode = "DRAFT-SalesOrder";

    //  ● Construction
    /** Creates a sales order module for the registry. */
    public SalesOrderDataModule() {
    }

    //  ● Document type
    /** Returns the installed sales order type. */
    @Override
    protected String draftDocumentTypeId() {
        return documentTypeId;
    }

    //  ● Related documents
    /** Creates an unsaved delivery note draft owned by the caller. */
    public SalesDeliveryNoteDataModule createDeliveryNote() throws SQLException {
        return (SalesDeliveryNoteDataModule) createTransformedDocument("SalesDeliveryNote");
    }
    /** Reports whether the current document permits a delivery note. */
    public boolean canCreateDeliveryNote() {
        return canTransformQuantity("ExecutedQuantity");
    }
}
