/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.desktop;

import tripous.desktop.fx.GridActionType;
import tripous.desktop.fx.GridCommandContext;

/** Edits and displays customer receipt cancellation documents. */
public final class CustomerReceiptCancellationForm extends DocumentDataForm {
    //  ● Settlements
    /** Prevents adding settlement lines to a cancellation. */
    @Override
    public boolean canExecuteGridCommand(GridCommandContext context) {
        if (context != null && context.command().actionType() == GridActionType.Add
                && "PaymentSettlement".equals(context.table().name())) {
            return false;
        }
        return super.canExecuteGridCommand(context);
    }

    //  ● Posting
    /** Supplies the posting command caption. */
    @Override
    protected String postCommandTitle() {
        return "Post Customer Receipt Cancellation";
    }
}
