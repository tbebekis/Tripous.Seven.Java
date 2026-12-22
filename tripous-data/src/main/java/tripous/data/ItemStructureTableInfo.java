/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.JsonProperty;

import java.util.ArrayList;
import java.util.List;

/** Describes a single item table, its fields and its nested details. */
public class ItemStructureTableInfo {
    private String name;
    private String title;
    private String alias;
    private String keyField;
    private String masterField;
    private String detailField;
    private String masterName;
    private List<String> detailNames = new ArrayList<>();
    private boolean isDetail;
    private boolean isUiVisible;
    private boolean isOneToOne;
    private int fieldCount;
    private int visibleFieldCount;
    private int joinCount;
    private List<ItemStructureFieldInfo> fields = new ArrayList<>();
    private List<ItemStructureTableInfo> details = new ArrayList<>();

    //  ● Construction
    /** Creates an empty ItemStructureTableInfo for population or JSON input. */
    public ItemStructureTableInfo() {
    }

    //  ● Properties
    /** Returns the table name. */
    public String name() {
        return name;
    }
    /** Sets the table name. */
    public void setName(String value) {
        name = value;
    }
    /** Returns the resolved table title. */
    public String title() {
        return title;
    }
    /** Sets the resolved table title. */
    public void setTitle(String value) {
        title = value;
    }
    /** Returns the SQL alias. */
    public String alias() {
        return alias;
    }
    /** Sets the SQL alias. */
    public void setAlias(String value) {
        alias = value;
    }
    /** Returns the key field name. */
    public String keyField() {
        return keyField;
    }
    /** Sets the key field name. */
    public void setKeyField(String value) {
        keyField = value;
    }
    /** Returns the linking field on the master. */
    public String masterField() {
        return masterField;
    }
    /** Sets the linking field on the master. */
    public void setMasterField(String value) {
        masterField = value;
    }
    /** Returns the linking field on this detail. */
    public String detailField() {
        return detailField;
    }
    /** Sets the linking field on this detail. */
    public void setDetailField(String value) {
        detailField = value;
    }
    /** Returns the parent table name. */
    public String masterName() {
        return masterName;
    }
    /** Sets the parent table name. */
    public void setMasterName(String value) {
        masterName = value;
    }
    /** Returns the names of direct details in declaration order. */
    public List<String> detailNames() {
        return detailNames;
    }
    /** Sets the names of direct details in declaration order. */
    public void setDetailNames(List<String> value) {
        detailNames = value == null ? new ArrayList<>() : value;
    }
    /** Returns whether this table is a detail. */
    @JsonProperty("IsDetail")
    public boolean isDetail() {
        return isDetail;
    }
    /** Sets whether this table is a detail. */
    @JsonProperty("IsDetail")
    public void setDetail(boolean value) {
        isDetail = value;
    }
    /** Returns whether the table is visible in the UI. */
    @JsonProperty("IsUiVisible")
    public boolean isUiVisible() {
        return isUiVisible;
    }
    /** Sets whether the table is visible in the UI. */
    @JsonProperty("IsUiVisible")
    public void setUiVisible(boolean value) {
        isUiVisible = value;
    }
    /** Returns whether this is a one-to-one relationship. */
    @JsonProperty("IsOneToOne")
    public boolean isOneToOne() {
        return isOneToOne;
    }
    /** Sets whether this is a one-to-one relationship. */
    @JsonProperty("IsOneToOne")
    public void setOneToOne(boolean value) {
        isOneToOne = value;
    }
    /** Returns the number of declared fields. */
    public int fieldCount() {
        return fieldCount;
    }
    /** Sets the number of declared fields. */
    public void setFieldCount(int value) {
        fieldCount = value;
    }
    /** Returns the number of visible fields. */
    public int visibleFieldCount() {
        return visibleFieldCount;
    }
    /** Sets the number of visible fields. */
    public void setVisibleFieldCount(int value) {
        visibleFieldCount = value;
    }
    /** Returns the number of direct joins. */
    public int joinCount() {
        return joinCount;
    }
    /** Sets the number of direct joins. */
    public void setJoinCount(int value) {
        joinCount = value;
    }
    /** Returns the field descriptions in declaration order. */
    public List<ItemStructureFieldInfo> fields() {
        return fields;
    }
    /** Sets the field descriptions in declaration order. */
    public void setFields(List<ItemStructureFieldInfo> value) {
        fields = value == null ? new ArrayList<>() : value;
    }
    /** Returns the nested detail descriptions. */
    public List<ItemStructureTableInfo> details() {
        return details;
    }
    /** Sets the nested detail descriptions. */
    public void setDetails(List<ItemStructureTableInfo> value) {
        details = value == null ? new ArrayList<>() : value;
    }
}
