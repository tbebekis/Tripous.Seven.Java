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
    private int activationDepth = 1;

    //  ● Private methods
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

    /** Resolves activation through all ancestor tables. */
    private boolean restrictionsActive() {
        return activationDepth > 0
                && (master.master() == null || master.master().details().restrictionsActive());
    }
    /** Applies the effective activation state to each detail in this branch. */
    private void synchronizeRestrictions() {
        boolean active = restrictionsActive();
        for (MemTable detail : tables()) {
            detail.dataView().setMasterRestrictionActive(active);
            detail.details().synchronizeRestrictions();
        }
    }
    /** Checks all attached relations before activating a branch. */
    private void checkRelations() {
        for (MemTable detail : tables) {
            detail.checkRelationSchema();
            detail.details().checkRelations();
        }
    }

    /** Rejects column types outside the MemTable relation contract. */
    private static void checkRelationFieldType(DataColumn<?> col) {
        if (!MemTable.isSupportedRelationFieldType(col.type())) {
            throw new IllegalArgumentException("Unsupported relation field type for '" + col.name()
                    + "': " + col.type().getTypeName());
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
        add(detail, master.getColumns(detail.masterFields().toArray(String[]::new)),
                detail.getColumns(detail.detailFields().toArray(String[]::new)));
    }
    /** Adds a detail relation with one key column on each side. */
    public void add(MemTable detail, DataColumn<?> colMaster, DataColumn<?> colDetail) {
        add(detail, List.of(colMaster), List.of(colDetail));
    }
    /** Registers and connects a validated relation. */
    void add(MemTable detail, List<DataColumn<?>> masterKeys, List<DataColumn<?>> detailKeys) {
        Objects.requireNonNull(detail, "detail");
        if (master.isLoadingData() || detail.isLoadingData()) {
            throw new IllegalStateException("Cannot attach a detail during data loading");
        }
        if (detail.master() != null) {
            throw new IllegalArgumentException("The detail already has a master table");
        }
        for (MemTable ancestor = master; ancestor != null; ancestor = ancestor.master()) {
            if (ancestor == detail) {
                throw new IllegalArgumentException("Master-detail relations cannot form a cycle");
            }
        }
        checkTableNames(detail);
        for (DataColumn<?> col : masterKeys) {
            checkRelationFieldType(col);
        }
        for (DataColumn<?> col : detailKeys) {
            checkRelationFieldType(col);
        }
        var change = new MemTable.MasterChangedArgs(detail, null, master);
        detail.dataView().setMasterSource(master.dataView(), masterKeys, detailKeys, restrictionsActive(), () -> {
            detail.adjustEventSuspension(master.eventsDisableCount());
            detail.notifyMasterChanging(change);
            detail.attachToMaster(master, masterKeys, detailKeys);
            tables.add(detail);
        });
        detail.details().synchronizeRestrictions();
        detail.notifyMasterChanged(change);
    }
    /** Removes a detail relation so the table can be attached to another master. */
    public boolean remove(MemTable detail) {
        if (!tables.contains(detail)) {
            return false;
        }
        if (master.isLoadingData() || detail.isLoadingData()) {
            throw new IllegalStateException("Cannot detach a detail during data loading");
        }
        var change = new MemTable.MasterChangedArgs(detail, master, null);
        detail.notifyMasterChanging(change);
        tables.remove(detail);
        detail.detachFromMaster();
        detail.details().synchronizeRestrictions();
        try {
            detail.notifyMasterChanged(change);
        } finally {
            detail.adjustEventSuspension(-master.eventsDisableCount());
        }
        return true;
    }

    //  ● Relation activation
    /** Copies the activation level before attaching a copied branch. */
    void copyActivationFrom(DetailList source) {
        activationDepth = source.activationDepth;
    }
    /** Reports whether this branch's master filters are active. */
    public boolean active() {
        return restrictionsActive();
    }
    /** Acquires or releases one activation level for this detail branch. */
    public void setActive(boolean active) {
        if (active) {
            if (activationDepth == 0) {
                checkRelations();
            }
            if (++activationDepth == 1) {
                synchronizeRestrictions();
            }
        } else if (activationDepth > 0 && --activationDepth == 0) {
            synchronizeRestrictions();
        }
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
