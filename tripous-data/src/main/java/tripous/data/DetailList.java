/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.TreeSet;

/** Connects a master table to its details through their work views. */
public final class DetailList {
    private final MemTable master;
    private final List<MemTable> tables = new ArrayList<>();

    //  ● Private methods
    /** Resolves configured names to columns in their declared order. */
    private static List<DataColumn<?>> columns(MemTable table, List<String> names) {
        var columns = new ArrayList<DataColumn<?>>(names.size());
        for (String name : names) {
            var col = table.findColumn(name);
            if (col == null) {
                throw new IllegalArgumentException("Unknown relation column: " + name);
            }
            columns.add(col);
        }
        return columns;
    }

    /** Checks names across the existing tree and the branch being attached. */
    private void checkTableNames(MemTable detail) {
        MemTable root = master;
        while (root.master() != null) {
            root = root.master();
        }
        var names = new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
        var tablesInBothBranches = new ArrayList<>(root.getTreeAsFlatList());
        tablesInBothBranches.addAll(detail.getTreeAsFlatList());
        for (MemTable table : tablesInBothBranches) {
            if (!names.add(table.name())) {
                throw new IllegalArgumentException("Duplicate table name: " + table.name());
            }
        }
    }

    //  ● Construction
    /** Creates the detail collection for the supplied master. */
    DetailList(MemTable master) {
        this.master = master;
    }

    //  ● Relations
    /** Returns the detail tables in registration order. */
    public List<MemTable> tables() {
        return List.copyOf(tables);
    }
    /** Adds a detail using its declared master and detail field names. */
    public void add(MemTable detail) {
        Objects.requireNonNull(detail, "detail");
        add(detail, columns(master, detail.masterFields()), columns(detail, detail.detailFields()));
    }
    /** Adds a detail relation with one key column on each side. */
    public void add(MemTable detail, DataColumn<?> colMaster, DataColumn<?> colDetail) {
        add(detail, List.of(colMaster), List.of(colDetail));
    }
    /** Registers and connects a validated relation. */
    private void add(MemTable detail, List<DataColumn<?>> masterKeys, List<DataColumn<?>> detailKeys) {
        Objects.requireNonNull(detail, "detail");
        if (detail.master() != null) {
            throw new IllegalArgumentException("The detail already has a master table");
        }
        for (MemTable ancestor = master; ancestor != null; ancestor = ancestor.master()) {
            if (ancestor == detail) {
                throw new IllegalArgumentException("Master-detail relations cannot form a cycle");
            }
        }
        checkTableNames(detail);
        var change = new MemTable.MasterChangedArgs(detail, null, master);
        detail.dataView().setMasterSource(master.dataView(), masterKeys, detailKeys, () -> {
            detail.notifyMasterChanging(change);
            detail.attachToMaster(master, masterKeys, detailKeys);
            tables.add(detail);
        });
        detail.notifyMasterChanged(change);
    }
    /** Removes a detail relation so the table can be attached to another master. */
    public boolean remove(MemTable detail) {
        if (!tables.contains(detail)) {
            return false;
        }
        var change = new MemTable.MasterChangedArgs(detail, master, null);
        detail.notifyMasterChanging(change);
        tables.remove(detail);
        detail.detachFromMaster();
        detail.notifyMasterChanged(change);
        return true;
    }

    //  ● Detail lookup
    /** Reports whether the table is a direct detail. */
    public boolean contains(MemTable detail) {
        return tables.contains(detail);
    }
    /** Reports whether a direct detail has the given name, ignoring case. */
    public boolean contains(String name) {
        return find(name) != null;
    }
    /** Finds the direct detail with the given name, ignoring case, or returns null. */
    public MemTable find(String name) {
        for (MemTable detail : tables) {
            if (detail.name().equalsIgnoreCase(name)) {
                return detail;
            }
        }
        return null;
    }
    /** Returns a named direct detail or throws if it is absent. */
    public MemTable get(String name) {
        MemTable detail = find(name);
        if (detail == null) {
            throw new NoSuchElementException("Table '" + name + "' was not found in '" + master.name() + "' details");
        }
        return detail;
    }
}
