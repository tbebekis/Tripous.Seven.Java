/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.Objects;

/** Describes a table trigger. */
public class DbMetaTrigger extends DbMetaObject {
    private String tableName = "";
    private String triggerType = "";

    //  ● Construction
    /** Creates an empty trigger description. */
    public DbMetaTrigger() {
    }

    //  ● Properties
    /** Returns the owning table name. */
    public String tableName() {
        return tableName;
    }
    /** Sets the owning table name. */
    public void setTableName(String tableName) {
        this.tableName = Objects.requireNonNullElse(tableName, "");
    }
    /** Returns the native trigger type. */
    public String triggerType() {
        return triggerType;
    }
    /** Sets the native trigger type. */
    public void setTriggerType(String triggerType) {
        this.triggerType = Objects.requireNonNullElse(triggerType, "");
    }
    /** Returns the display text derived from the current metadata. */
    @Override
    public String displayText() {
        return triggerType.isBlank() ? name() : name() + " " + triggerType;
    }
}
