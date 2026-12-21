/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.Objects;

/** Describes a stored routine. */
public class DbMetaProcedure extends DbMetaObject {
    private String procedureType = "";

    //  ● Construction
    /** Creates an empty procedure description. */
    public DbMetaProcedure() {
    }

    //  ● Properties
    /** Returns the native routine type. */
    public String procedureType() {
        return procedureType;
    }
    /** Sets the native routine type. */
    public void setProcedureType(String procedureType) {
        this.procedureType = Objects.requireNonNullElse(procedureType, "");
    }
    /** Returns the display text derived from the current metadata. */
    @Override
    public String displayText() {
        return procedureType.isBlank() ? name() : name() + " (" + procedureType + ")";
    }
}
