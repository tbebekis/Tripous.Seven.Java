/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.webdesk;

/** Browser filter metadata without SQL values. */
public class WebFormSelectFilterPacket {
    private String name;
    private String titleKey;
    private String title;
    private String fieldName;
    private String filterDataType;
    private String boolOp;
    private String conditionOp;

    //  ● Construction
    /** Creates an empty packet for JSON input or provider output. */
    public WebFormSelectFilterPacket() {
    }

    //  ● Properties
    /** Returns the name. */
    public String name() {
        return name;
    }
    /** Sets the name. */
    public WebFormSelectFilterPacket setName(String value) {
        name = value;
        return this;
    }
    /** Returns the localization key. */
    public String titleKey() {
        return titleKey;
    }
    /** Sets the localization key. */
    public WebFormSelectFilterPacket setTitleKey(String value) {
        titleKey = value;
        return this;
    }
    /** Returns the localized title. */
    public String title() {
        return title;
    }
    /** Sets the localized title. */
    public WebFormSelectFilterPacket setTitle(String value) {
        title = value;
        return this;
    }
    /** Returns the field name. */
    public String fieldName() {
        return fieldName;
    }
    /** Sets the field name. */
    public WebFormSelectFilterPacket setFieldName(String value) {
        fieldName = value;
        return this;
    }
    /** Returns the field type name. */
    public String filterDataType() {
        return filterDataType;
    }
    /** Sets the field type name. */
    public WebFormSelectFilterPacket setFilterDataType(String value) {
        filterDataType = value;
        return this;
    }
    /** Returns the logical operator name. */
    public String boolOp() {
        return boolOp;
    }
    /** Sets the logical operator name. */
    public WebFormSelectFilterPacket setBoolOp(String value) {
        boolOp = value;
        return this;
    }
    /** Returns the comparison operator name. */
    public String conditionOp() {
        return conditionOp;
    }
    /** Sets the comparison operator name. */
    public WebFormSelectFilterPacket setConditionOp(String value) {
        conditionOp = value;
        return this;
    }
}
