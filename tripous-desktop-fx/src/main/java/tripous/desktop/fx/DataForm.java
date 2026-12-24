/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

/** Base type for a registered form backed by a data module. */
public class DataForm extends AppForm {
    //  ● Construction
    /** Creates the form before its opening context is attached. */
    public DataForm() {
    }

    //  ● Properties
    /** Returns the typed opening context, or null before setup. */
    public DataFormContext dataFormContext() {
        return context() instanceof DataFormContext opening ? opening : null;
    }
}
