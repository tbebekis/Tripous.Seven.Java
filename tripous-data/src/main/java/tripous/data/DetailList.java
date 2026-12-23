/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.TreeSet;

/** Connects a master table to its details through their work views. */
public final class DetailList implements Iterable<MemTable> {
    private final MemTable master;
    private final List<MemTable> tables = new ArrayList<>();
    private int activationDepth;

    //  ● Private methods
    /** Prevents detachment while either endpoint is loading data. */
    private void checkCanDetach(MemTable tblDetail) {
        if (master.isLoadingData() || tblDetail.isLoadingData()) {
            throw new IllegalStateException("Cannot detach a detail during data loading");
        }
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

    /** Checks the whole branch before changing any activation counters or filters. */
    private void checkRelations(MemTable tblSource) {
        // An independently active list keeps its children's settings when its master inherits new ones.
        boolean inherit = tblSource != null && !active();
        var tblComparison = tblSource == null ? master : tblSource;
        for (var tblDetail : tables) {
            tblDetail.resolveRelation(master, tblDetail.explicitRelation(), inherit ? null : tblComparison);
            tblDetail.dataView().checkMasterSource(master.dataView());
            tblDetail.details().checkRelations(inherit ? tblSource : null);
        }
    }
    /** Validates inherited settings throughout the branch before changing any activation level. */
    private void stageComparisons(MemTable tblDetail, List<Runnable> updates) {
        updates.add(tblDetail.stageComparison(master.locale(), master.caseSensitive()));
        if (!tblDetail.detailsActive()) {
            for (var tblChild : tblDetail.details().tables) {
                stageComparisons(tblChild, updates);
            }
        }
    }
    /** Acquires one level on a child and applies the current master key. */
    private static void activateDetail(MemTable tblDetail) {
        tblDetail.details().acquire();
        tblDetail.activateRelation();
    }
    /** Propagates only the first activation to the already validated children. */
    private void acquire() {
        if (++activationDepth == 1) {
            tables().forEach(DetailList::activateDetail);
        }
    }

    //  ● Construction
    /** Creates the detail collection for the supplied master. */
    DetailList(MemTable master) {
        this.master = master;
    }

    //  ● Collection access
    /** Returns the number of direct details. */
    public int size() {
        return tables.size();
    }
    /** Reports whether the master has no direct details. */
    public boolean isEmpty() {
        return tables.isEmpty();
    }
    /** Returns the direct detail at the zero-based registration index. */
    public MemTable get(int index) {
        return tables.get(index);
    }
    /** Iterates over a snapshot in registration order without supporting removal. */
    @Override
    public Iterator<MemTable> iterator() {
        return tables().iterator();
    }
    /** Returns the detail tables in registration order. */
    public List<MemTable> tables() {
        return List.copyOf(tables);
    }

    //  ● Relations
    /** Attaches a detail whose declared field names are resolved when the relation is used. */
    public void add(MemTable detail) {
        add(detail, null);
    }
    /** Attaches a detail with an explicit pair of key columns. */
    public void add(MemTable detail, DataColumn<?> colMaster, DataColumn<?> colDetail) {
        add(detail, new MemTable.RelationColumns(List.of(colMaster), List.of(colDetail)));
    }
    /** Checks topology immediately and validates columns before joining an active tree. */
    void add(MemTable detail, MemTable.RelationColumns relation) {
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
        detail.dataView().checkMasterSource(master.dataView());
        var updates = new ArrayList<Runnable>();
        if (active()) {
            try {
                detail.resolveRelation(master, relation, null);
                detail.details().checkRelations(master);
            } catch (IllegalStateException ex) {
                throw new IllegalArgumentException(ex.getMessage(), ex);
            }
            stageComparisons(detail, updates);
        }
        var change = new MemTable.MasterChangedArgs(detail, null, master);
        detail.adjustEventSuspension(master.eventsDisableCount());
        detail.notifyMasterChanging(change);
        detail.attachToMaster(master, relation);
        tables.add(detail);
        if (active()) {
            updates.forEach(Runnable::run);
            activateDetail(detail);
        }
        detail.notifyMasterChanged(change);
    }
    /** Removes a detail relation so the table can be attached to another master. */
    public boolean remove(MemTable detail) {
        if (!tables.contains(detail)) {
            return false;
        }
        checkCanDetach(detail);
        var change = new MemTable.MasterChangedArgs(detail, master, null);
        detail.notifyMasterChanging(change);
        if (active()) {
            detail.setDetailsActive(false);
        }
        tables.remove(detail);
        detail.detachFromMaster();
        try {
            detail.notifyMasterChanged(change);
        } finally {
            detail.adjustEventSuspension(-master.eventsDisableCount());
        }
        return true;
    }
    /** Disconnects direct details in reverse order, preserving their own subtrees. */
    public void clear() {
        tables.forEach(this::checkCanDetach);
        for (var tblDetail : tables().reversed()) {
            remove(tblDetail);
        }
    }

    //  ● Relation activation
    /** Copies the activation level before attaching a copied branch. */
    void copyActivationFrom(DetailList source, boolean inherited) {
        // Attaching the copy to an active parent will acquire the inherited level again.
        activationDepth = Math.max(0, source.activationDepth - (inherited ? 1 : 0));
    }
    /** Reports whether this branch follows its current master row. */
    public boolean active() {
        return activationDepth > 0;
    }
    /** Acquires or releases one level. Only the outer transitions change child filters. */
    public void setActive(boolean active) {
        if (active) {
            if (!active()) {
                checkRelations(master);
                var updates = new ArrayList<Runnable>();
                tables.forEach(tblDetail -> stageComparisons(tblDetail, updates));
                updates.forEach(Runnable::run);
            }
            acquire();
        } else if (activationDepth > 0 && --activationDepth == 0) {
            for (var tblDetail : tables()) {
                tblDetail.setDetailsActive(false);
                tblDetail.dataView().clearMasterSource();
            }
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
