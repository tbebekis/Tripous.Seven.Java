/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

/** Edits system languages with a code that can be entered only during insertion. */
public final class SysLanguagesForm extends DataForm {
    //  ● Construction
    /** Creates an unbound language form for the desktop registry. */
    public SysLanguagesForm() {
    }

    //  ● Form state
    /** Reapplies field restrictions when entering an item or returning from an insert. */
    @Override
    protected void formStateChanged() {
        super.formStateChanged();
        if (itemPage() != null && (formState() == DataFormState.Insert || formState() == DataFormState.Edit)) {
            itemPage().setReadOnly(isReadOnlyForm());
        }
    }
}
