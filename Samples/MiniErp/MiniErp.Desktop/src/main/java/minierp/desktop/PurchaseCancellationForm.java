/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.desktop;

/** Displays and edits a purchase cancellation. */
public final class PurchaseCancellationForm extends DocumentDataForm {
    //  ● Posting
    /** Supplies the posting command caption. */
    @Override
    protected String postCommandTitle() {
        return "Post Purchase Cancellation";
    }
}
