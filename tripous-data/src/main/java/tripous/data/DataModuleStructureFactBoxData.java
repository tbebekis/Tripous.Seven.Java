/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** Describes the module and its item tree without retaining live descriptors. */
public class DataModuleStructureFactBoxData {
    private String moduleName;
    private String moduleTitle;
    private String moduleGroup;
    private String moduleClassName;
    private int tableCount;
    private int stockCount;
    private int visibleTableCount;
    private ItemStructureTableInfo table;

    //  ● Construction
    /** Creates an empty DataModuleStructureFactBoxData for population or JSON input. */
    public DataModuleStructureFactBoxData() {
    }

    //  ● Properties
    /** Returns the module name. */
    public String moduleName() {
        return moduleName;
    }
    /** Sets the module name. */
    public void setModuleName(String value) {
        moduleName = value;
    }
    /** Returns the resolved module title. */
    public String moduleTitle() {
        return moduleTitle;
    }
    /** Sets the resolved module title. */
    public void setModuleTitle(String value) {
        moduleTitle = value;
    }
    /** Returns the module group. */
    public String moduleGroup() {
        return moduleGroup;
    }
    /** Sets the module group. */
    public void setModuleGroup(String value) {
        moduleGroup = value;
    }
    /** Returns the runtime module class name. */
    public String moduleClassName() {
        return moduleClassName;
    }
    /** Sets the runtime module class name. */
    public void setModuleClassName(String value) {
        moduleClassName = value;
    }
    /** Returns the total number of item tables. */
    public int tableCount() {
        return tableCount;
    }
    /** Sets the total number of item tables. */
    public void setTableCount(int value) {
        tableCount = value;
    }
    /** Returns the number of independent stock queries. */
    public int stockCount() {
        return stockCount;
    }
    /** Sets the number of independent stock queries. */
    public void setStockCount(int value) {
        stockCount = value;
    }
    /** Returns the number of item tables visible in the UI. */
    public int visibleTableCount() {
        return visibleTableCount;
    }
    /** Sets the number of item tables visible in the UI. */
    public void setVisibleTableCount(int value) {
        visibleTableCount = value;
    }
    /** Returns the root of the item structure. */
    public ItemStructureTableInfo table() {
        return table;
    }
    /** Sets the root of the item structure. */
    public void setTable(ItemStructureTableInfo value) {
        table = value;
    }
}
