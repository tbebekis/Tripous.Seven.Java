/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.Objects;

/** A connection option with its original keyword and decoded text value. */
public final class DbConProp {
    private DbConPropType propType;
    private String keyword;
    private String value;

    //  ● Construction
    /** Creates an empty property with the first C# enum value as its type. */
    public DbConProp() {
        this(DbConPropType.Server, null, "");
    }
    /** Creates a property with an optional original keyword. */
    public DbConProp(DbConPropType propType, String keyword, String value) {
        this.propType = Objects.requireNonNull(propType, "propType");
        this.keyword = keyword;
        this.value = value;
    }

    //  ● Properties
    /** Returns the logical property type. */
    public DbConPropType propType() {
        return propType;
    }
    /** Sets the logical property type. */
    public void setPropType(DbConPropType propType) {
        this.propType = Objects.requireNonNull(propType, "propType");
    }
    /** Returns the original keyword, or null when none was supplied. */
    public String keyword() {
        return keyword;
    }
    /** Preserves the supplied keyword spelling. */
    public void setKeyword(String keyword) {
        this.keyword = keyword;
    }
    /** Returns the decoded option value. */
    public String value() {
        return value;
    }
    /** Sets the option value without trimming or converting it. */
    public void setValue(String value) {
        this.value = value;
    }

    //  ● Display
    /** Displays only the keyword or logical name, keeping the value private. */
    @Override
    public String toString() {
        return keyword != null ? keyword : propType.name();
    }
}
