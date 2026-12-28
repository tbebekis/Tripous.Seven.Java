/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.desktop;

/** Displays and edits a purchase credit note. */
public final class PurchaseCreditNoteForm extends DocumentDataForm {
    //  ● Posting
    /** Supplies the posting command caption. */
    @Override
    protected String postCommandTitle() {
        return "Post Purchase Credit Note";
    }
}
