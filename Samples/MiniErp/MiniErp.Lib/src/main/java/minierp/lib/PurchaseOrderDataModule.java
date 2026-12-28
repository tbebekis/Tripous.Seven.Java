/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.sql.SQLException;

/** Maintains purchase orders. */
public final class PurchaseOrderDataModule extends PurchaseDataModule {
    //  ● Construction
    /** Creates a purchase order module for the registry. */
    public PurchaseOrderDataModule() {
    }

    //  ● Document type
    /** Returns the installed purchase order type. */
    @Override
    protected String draftDocumentTypeId() throws SQLException {
        return resolveDocumentTypeId("PUR-ORD");
    }

    //  ● Related documents
    /** Creates an unsaved delivery note draft owned by the caller. */
    public PurchaseDeliveryNoteDataModule createDeliveryNote() throws SQLException {
        return (PurchaseDeliveryNoteDataModule) createTransformedDocument("PurchaseDeliveryNote");
    }
    /** Reports whether the current document permits a delivery note. */
    public boolean canCreateDeliveryNote() {
        return canTransformQuantity("ExecutedQuantity");
    }
}
