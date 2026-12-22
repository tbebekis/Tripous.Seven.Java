/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.JsonProperty;

/** Describes one field in the structure of an item table. */
public class ItemStructureFieldInfo {
    private String name;
    private String title;
    private String dataType;
    private String group;
    private int maxLength;
    private int displayWidth;
    private int decimals;
    private boolean isNullable;
    private boolean isVisible;
    private boolean isRequired;
    private boolean isReadOnly;
    private String lookupSource;
    private String locator;
    private String defaultValue;
    private String expression;
    private String snapshotOf;
    private String flags;

    //  ● Construction
    /** Creates an empty ItemStructureFieldInfo for population or JSON input. */
    public ItemStructureFieldInfo() {
    }

    //  ● Properties
    /** Returns the field name. */
    public String name() {
        return name;
    }
    /** Sets the field name. */
    public void setName(String value) {
        name = value;
    }
    /** Returns the resolved field title. */
    public String title() {
        return title;
    }
    /** Sets the resolved field title. */
    public void setTitle(String value) {
        title = value;
    }
    /** Returns the field type name. */
    public String dataType() {
        return dataType;
    }
    /** Sets the field type name. */
    public void setDataType(String value) {
        dataType = value;
    }
    /** Returns the presentation group. */
    public String group() {
        return group;
    }
    /** Sets the presentation group. */
    public void setGroup(String value) {
        group = value;
    }
    /** Returns the maximum field length. */
    public int maxLength() {
        return maxLength;
    }
    /** Sets the maximum field length. */
    public void setMaxLength(int value) {
        maxLength = value;
    }
    /** Returns the suggested display width. */
    public int displayWidth() {
        return displayWidth;
    }
    /** Sets the suggested display width. */
    public void setDisplayWidth(int value) {
        displayWidth = value;
    }
    /** Returns the number of decimal places. */
    public int decimals() {
        return decimals;
    }
    /** Sets the number of decimal places. */
    public void setDecimals(int value) {
        decimals = value;
    }
    /** Returns whether the field allows null. */
    @JsonProperty("IsNullable")
    public boolean isNullable() {
        return isNullable;
    }
    /** Sets whether the field allows null. */
    @JsonProperty("IsNullable")
    public void setNullable(boolean value) {
        isNullable = value;
    }
    /** Returns whether the field is visible. */
    @JsonProperty("IsVisible")
    public boolean isVisible() {
        return isVisible;
    }
    /** Sets whether the field is visible. */
    @JsonProperty("IsVisible")
    public void setVisible(boolean value) {
        isVisible = value;
    }
    /** Returns whether the field is required. */
    @JsonProperty("IsRequired")
    public boolean isRequired() {
        return isRequired;
    }
    /** Sets whether the field is required. */
    @JsonProperty("IsRequired")
    public void setRequired(boolean value) {
        isRequired = value;
    }
    /** Returns whether any read-only flag applies. */
    @JsonProperty("IsReadOnly")
    public boolean isReadOnly() {
        return isReadOnly;
    }
    /** Sets whether any read-only flag applies. */
    @JsonProperty("IsReadOnly")
    public void setReadOnly(boolean value) {
        isReadOnly = value;
    }
    /** Returns the lookup source name. */
    public String lookupSource() {
        return lookupSource;
    }
    /** Sets the lookup source name. */
    public void setLookupSource(String value) {
        lookupSource = value;
    }
    /** Returns the locator name. */
    public String locator() {
        return locator;
    }
    /** Sets the locator name. */
    public void setLocator(String value) {
        locator = value;
    }
    /** Returns the declared default value. */
    public String defaultValue() {
        return defaultValue;
    }
    /** Sets the declared default value. */
    public void setDefaultValue(String value) {
        defaultValue = value;
    }
    /** Returns the calculated expression. */
    public String expression() {
        return expression;
    }
    /** Sets the calculated expression. */
    public void setExpression(String value) {
        expression = value;
    }
    /** Returns the source of the snapshot. */
    public String snapshotOf() {
        return snapshotOf;
    }
    /** Sets the source of the snapshot. */
    public void setSnapshotOf(String value) {
        snapshotOf = value;
    }
    /** Returns the comma-separated field flags. */
    public String flags() {
        return flags;
    }
    /** Sets the comma-separated field flags. */
    public void setFlags(String value) {
        flags = value;
    }
}
