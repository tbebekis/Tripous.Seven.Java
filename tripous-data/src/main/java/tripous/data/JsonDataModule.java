/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.JsonProperty;
import tripous.UserLevel;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Captures the client-visible state of an initialized editing session. */
public class JsonDataModule {
    private String group;
    private String description;
    private boolean isSingleSelect;
    private boolean useFilters = true;
    private UserLevel securityLevel = UserLevel.None;
    private String rowVersionFieldName;
    private boolean requireRowVersionOnDelete;
    private String itemCaptionField;
    private String name;
    private String title;
    private String titleKey;
    private Map<String, List<String>> detailOrder = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    private List<String> queryNames = new ArrayList<>();
    private int state;
    private boolean cascadeDeletes = true;
    private boolean guidOids = true;
    private JsonDataTable listTable;
    private List<JsonDataTable> tables = new ArrayList<>();
    private String itemTableName;
    private List<JsonDataTable> stocks = new ArrayList<>();

    //  ● Construction
    /** Creates an empty packet for JSON input. */
    public JsonDataModule() {
    }
    /** Copies list, item and stock tables without reloading the session. */
    public JsonDataModule(DataModule source) {
        if (!source.isInitialized()) {
            throw new IllegalStateException("The data module must be initialized.");
        }
        var definition = source.moduleDef();
        name = source.name();
        title = definition.title();
        titleKey = definition.titleKey();
        group = definition.group();
        description = definition.description();
        isSingleSelect = definition.isSingleSelect();
        useFilters = definition.useFilters();
        securityLevel = definition.securityLevel();
        rowVersionFieldName = definition.rowVersionFieldName();
        requireRowVersionOnDelete = definition.requireRowVersionOnDelete();
        itemCaptionField = definition.itemCaptionField();
        definition.detailOrder().forEach((key, order) ->
                detailOrder.put(key, order == null ? new ArrayList<>() : new ArrayList<>(order)));
        for (var select : definition.selectList()) {
            queryNames.add(select.name());
        }
        state = source.state().value();
        cascadeDeletes = definition.cascadeDeletes();
        guidOids = definition.guidOids();
        listTable = new JsonDataTable(source.listTable());
        itemTableName = source.itemTable().name();
        var definitions = definition.getTables();
        for (var tbl : source.tables()) {
            var table = definitions.stream().filter(item -> item.name().equalsIgnoreCase(tbl.name()))
                    .findFirst().orElse(null);
            tables.add(new JsonDataTable(tbl, table));
        }
        for (var tblStock : source.stocks()) {
            stocks.add(new JsonDataTable(tblStock, null, definition.stocks().find(tblStock.name())));
        }
    }

    //  ● Properties
    /** Returns the group. */
    public String group() {
        return group;
    }
    /** Sets the group. */
    public void setGroup(String value) {
        group = value;
    }
    /** Returns the description. */
    public String description() {
        return description;
    }
    /** Sets the description. */
    public void setDescription(String value) {
        description = value;
    }
    /** Returns whether only one query is available. */
    @JsonProperty("IsSingleSelect")
    public boolean isSingleSelect() {
        return isSingleSelect;
    }
    /** Sets whether only one query is available. */
    @JsonProperty("IsSingleSelect")
    public void setSingleSelect(boolean value) {
        isSingleSelect = value;
    }
    /** Returns whether list queries use filters. */
    public boolean useFilters() {
        return useFilters;
    }
    /** Sets whether list queries use filters. */
    public void setUseFilters(boolean value) {
        useFilters = value;
    }
    /** Preserves the packet array format with at most one required level. */
    public List<String> securityLevel() {
        return securityLevel == UserLevel.None ? List.of() : List.of(securityLevel.name());
    }
    /** Rejects composite requirements instead of selecting one of the supplied levels. */
    public void setSecurityLevel(List<String> value) {
        if (value == null || value.size() > 1) {
            throw new IllegalArgumentException("Expected zero or one security level.");
        }
        securityLevel = value.isEmpty() ? UserLevel.None : UserLevel.valueOf(value.getFirst());
    }
    /** Returns the list field containing the version seen by the client. */
    public String rowVersionFieldName() {
        return rowVersionFieldName;
    }
    /** Sets the name of the version field in this packet. */
    public void setRowVersionFieldName(String value) {
        rowVersionFieldName = value;
    }
    /** Returns whether the server requires a version for deletion. */
    public boolean requireRowVersionOnDelete() {
        return requireRowVersionOnDelete;
    }
    /** Sets the advertised deletion policy in this packet. */
    public void setRequireRowVersionOnDelete(boolean value) {
        requireRowVersionOnDelete = value;
    }
    /** Returns the item caption field. */
    public String itemCaptionField() {
        return itemCaptionField;
    }
    /** Sets the item caption field. */
    public void setItemCaptionField(String value) {
        itemCaptionField = value;
    }
    /** Returns the name. */
    public String name() {
        return name;
    }
    /** Sets the name. */
    public void setName(String value) {
        name = value;
    }
    /** Returns the title. */
    public String title() {
        return title;
    }
    /** Sets the title. */
    public void setTitle(String value) {
        title = value;
    }
    /** Returns the title key. */
    public String titleKey() {
        return titleKey;
    }
    /** Sets the title key. */
    public void setTitleKey(String value) {
        titleKey = value;
    }
    /** Returns the detail order for each master table. */
    public Map<String, List<String>> detailOrder() {
        return detailOrder;
    }
    /** Sets the detail order for each master table. */
    public void setDetailOrder(Map<String, List<String>> value) {
        detailOrder = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        if (value != null) {
            detailOrder.putAll(value);
        }
    }
    /** Returns the query names. */
    public List<String> queryNames() {
        return queryNames;
    }
    /** Sets the query names. */
    public void setQueryNames(List<String> value) {
        queryNames = value;
    }
    /** Returns the numeric editing mode. */
    public int state() {
        return state;
    }
    /** Sets the numeric editing mode. */
    public void setState(int value) {
        state = value;
    }
    /** Returns whether deletes cascade to details. */
    public boolean cascadeDeletes() {
        return cascadeDeletes;
    }
    /** Sets whether deletes cascade to details. */
    public void setCascadeDeletes(boolean value) {
        cascadeDeletes = value;
    }
    /** Returns whether the module uses GUID identifiers. */
    public boolean guidOids() {
        return guidOids;
    }
    /** Sets whether the module uses GUID identifiers. */
    public void setGuidOids(boolean value) {
        guidOids = value;
    }
    /** Returns the list table. */
    public JsonDataTable listTable() {
        return listTable;
    }
    /** Sets the list table. */
    public void setListTable(JsonDataTable value) {
        listTable = value;
    }
    /** Returns the tables. */
    public List<JsonDataTable> tables() {
        return tables;
    }
    /** Sets the tables. */
    public void setTables(List<JsonDataTable> value) {
        tables = value;
    }
    /** Returns the item table name. */
    public String itemTableName() {
        return itemTableName;
    }
    /** Sets the item table name. */
    public void setItemTableName(String value) {
        itemTableName = value;
    }
    /** Returns the stocks. */
    public List<JsonDataTable> stocks() {
        return stocks;
    }
    /** Sets the stocks. */
    public void setStocks(List<JsonDataTable> value) {
        stocks = value;
    }
}
