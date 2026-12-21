/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous;

/** Common contract for Tripous descriptors. */
public interface IDef {
    //  ● Operations
    /** Validates the descriptor and throws if required information is missing. */
    void checkDescriptor();
    /** Copies descriptor data into this instance. */
    void assign(IDef source);
    /** Creates an independent copy of the descriptor. */
    IDef clone();
    /** Restores the defaults of a newly constructed descriptor. */
    void clear();
    /** Rebuilds runtime references after loading. */
    void updateReferences();

    //  ● Properties
    /** Returns the effective descriptor name. */
    String name();
    /** Sets the descriptor name. */
    void setName(String value);
    /** Returns the effective localization key. */
    String titleKey();
    /** Sets the localization key. */
    void setTitleKey(String value);
    /** Returns the display title. */
    @JsonIgnore
    String title();
    /** Returns application data attached at runtime. */
    @JsonIgnore
    Object tag();
}
