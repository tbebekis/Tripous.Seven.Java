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
import java.util.function.Consumer;
import java.util.Objects;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicLong;

/** An in-memory table with a dedicated view for data entry and detail relations. */
public final class MemTable extends DataTable {
    /** Describes a change to the detail table's parent. */
    public record MasterChangedArgs(MemTable detail, MemTable previousMaster, MemTable newMaster) {
    }

    private final List<Consumer<MasterChangedArgs>> masterChangingListeners = new ArrayList<>();
    private final List<Consumer<MasterChangedArgs>> masterChangedListeners = new ArrayList<>();
    private static final AtomicLong tableNumbers = new AtomicLong();
    private final DataView dataView;
    private final DetailList details;
    private MemTable master;
    private List<DataColumn<?>> masterKeys = List.of();
    private List<DataColumn<?>> detailKeys = List.of();

    //  ● Private methods
    /** Reports whether a detail row matches every part of the master's key. */
    private boolean matchesMasterKey(DataRow row, DataRow parent) {
        for (int i = 0; i < detailKeys.size(); i++) {
            if (!Objects.equals(row.get(detailKeys.get(i)), parent.get(masterKeys.get(i)))) {
                return false;
            }
        }
        return true;
    }

    /** Adds this subtree in master-first depth-first order. */
    private void appendTree(List<MemTable> tables) {
        tables.add(this);
        for (MemTable detail : details.tables()) {
            detail.appendTree(tables);
        }
    }

    //  ● Construction
    /** Creates a table with a dedicated work view. */
    public MemTable() {
        setName("MemTable" + tableNumbers.incrementAndGet());
        dataView = createDataView();
        details = new DetailList(this);
    }

    //  ● Work view
    /** Returns the table-owned work view used by the detail relations. */
    public DataView dataView() {
        if (isClosed()) {
            throw new IllegalStateException("DataTable is closed");
        }
        return dataView;
    }
    /** Returns the current row in the work view. */
    public DataRow currentRow() {
        return dataView().current();
    }
    /** Selects a row in the work view. */
    public void setCurrentRow(DataRow row) {
        dataView().select(row);
    }

    //  ● Master-detail relations
    /** Returns the detail relations owned by this table. */
    public DetailList details() {
        return details;
    }
    /** Returns the master table if this table is registered as a detail. */
    public MemTable master() {
        return master;
    }
    /** Records the master of this detail after validating the relationship. */
    void attachToMaster(MemTable master, List<DataColumn<?>> masterKeys, List<DataColumn<?>> detailKeys) {
        this.master = master;
        this.masterKeys = List.copyOf(masterKeys);
        this.detailKeys = List.copyOf(detailKeys);
    }

    /** Publishes the proposed parent change while the old relation is still in effect. */
    void notifyMasterChanging(MasterChangedArgs args) {
        List.copyOf(masterChangingListeners).forEach(listener -> listener.accept(args));
    }
    /** Publishes the parent change after the work view has synchronized. */
    void notifyMasterChanged(MasterChangedArgs args) {
        List.copyOf(masterChangedListeners).forEach(listener -> listener.accept(args));
    }

    //  ● Relation removal
    /** Drops the parent mapping and removes the master restriction from the work view. */
    void detachFromMaster() {
        master = null;
        masterKeys = List.of();
        detailKeys = List.of();
        if (!isClosed()) {
            dataView.clearMasterSource();
        }
    }

    //  ● Row creation
    /** Assigns the master's current key before publishing a new detail row. */
    @Override
    void applyNewRowContext(DataRow row) {
        if (master == null) {
            return;
        }
        DataRow parent = master.currentRow();
        if (parent == null) {
            throw new IllegalStateException("Select a master row with a key before adding a detail row");
        }
        var key = masterKeys.stream().map(parent::get).toList();
        if (key.contains(null)) {
            throw new IllegalStateException("Select a master row with a complete key before adding a detail row");
        }
        for (int i = 0; i < detailKeys.size(); i++) {
            row.set(detailKeys.get(i).name(), key.get(i));
        }
    }

    //  ● Detail deletion
    /** Returns active rows for the specified master, including rows hidden by the work view. */
    public List<DataRow> getChildRows(DataRow masterRow) {
        Objects.requireNonNull(masterRow, "masterRow");
        if (master == null) {
            throw new IllegalStateException("The detail has no master table");
        }
        if (masterRow.table() != master || !master.rows().contains(masterRow)) {
            throw new IllegalArgumentException("Expected an active row of the master table");
        }
        return rows().stream().filter(row -> matchesMasterKey(row, masterRow)).toList();
    }
    /** Deletes descendants of an active row from the deepest details upward. */
    public void deleteDetailRows(DataRow row) {
        Objects.requireNonNull(row, "row");
        if (row.table() != this || !rows().contains(row)) {
            throw new IllegalArgumentException("Expected an active row of this table");
        }
        for (MemTable detail : details.tables()) {
            var children = detail.getChildRows(row);
            for (DataRow child : children) {
                if (detail.rows().contains(child)) {
                    detail.deleteDetailRows(child);
                    detail.deleteRow(child);
                }
            }
        }
    }

    //  ● Tree traversal
    /** Returns this table followed by its descendants in depth-first registration order. */
    public List<MemTable> getTreeAsFlatList() {
        var tables = new ArrayList<MemTable>();
        appendTree(tables);
        return tables;
    }

    //  ● Tree schema
    /** Reports all schema errors in this table and its descendants. */
    public String getTopTableErrors() {
        var errors = new ArrayList<String>();
        var names = new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
        for (MemTable table : getTreeAsFlatList()) {
            String name = table.name();
            if (name.isBlank()) {
                errors.add("A table has no name.");
            } else if (!names.add(name)) {
                errors.add("Duplicate table name: " + name);
            }
            for (String key : table.keyFields()) {
                if (!table.containsColumn(key)) {
                    errors.add("Table '" + name + "' has no key column '" + key + "'.");
                }
            }
            if (table.master != null) {
                for (int i = 0; i < table.masterKeys.size(); i++) {
                    var parent = table.masterKeys.get(i);
                    var child = table.detailKeys.get(i);
                    if (!table.master.containsColumn(parent) || !table.containsColumn(child)
                            || parent.type() != child.type()) {
                        errors.add("Table '" + name + "' has incompatible relation columns '"
                                + parent.name() + "' and '" + child.name() + "'.");
                    }
                }
            }
        }
        return String.join(System.lineSeparator(), errors);
    }
    /** Throws if this table or one of its descendants has an invalid schema. */
    public void checkTopTableErrors() {
        String errors = getTopTableErrors();
        if (!errors.isEmpty()) {
            throw new IllegalStateException(errors);
        }
    }

    //  ● Tree change tracking
    /** Discards all rows from the tree while preserving schemas and relations. */
    public void clearAll() {
        details.tables().forEach(MemTable::clearAll);
        discardRows();
    }
    /** Deletes all rows from the tree and accepts the deletions. */
    public void deleteAll() {
        deleteAll(true);
    }
    /** Deletes rows from the deepest details upward and optionally accepts the deletions. */
    public void deleteAll(boolean acceptChangesToo) {
        details.tables().forEach(detail -> detail.deleteAll(acceptChangesToo));
        rows().forEach(this::deleteRow);
        if (acceptChangesToo) {
            acceptChanges();
        }
    }
    /** Reports pending changes anywhere in the table tree. */
    public boolean hasChangesAll() {
        return hasChanges() || details.tables().stream().anyMatch(MemTable::hasChangesAll);
    }
    /** Accepts changes in every detail subtree before accepting this table. */
    public void acceptChangesAll() {
        details.tables().forEach(MemTable::acceptChangesAll);
        acceptChanges();
    }
    /** Rejects changes in every detail subtree before rejecting this table. */
    public void rejectChangesAll() {
        details.tables().forEach(MemTable::rejectChangesAll);
        rejectChanges();
    }

    //  ● Subscriptions
    /** Registers a listener for changes about to be made to the master relation. */
    public void addMasterChangingListener(Consumer<MasterChangedArgs> listener) {
        masterChangingListeners.add(Objects.requireNonNull(listener, "listener"));
    }
    /** Removes a listener for upcoming master changes. */
    public void removeMasterChangingListener(Consumer<MasterChangedArgs> listener) {
        masterChangingListeners.remove(listener);
    }
    /** Registers a listener for completed master changes. */
    public void addMasterChangedListener(Consumer<MasterChangedArgs> listener) {
        masterChangedListeners.add(Objects.requireNonNull(listener, "listener"));
    }
    /** Removes a listener for completed master changes. */
    public void removeMasterChangedListener(Consumer<MasterChangedArgs> listener) {
        masterChangedListeners.remove(listener);
    }

    //  ● Lifecycle
    /** Closes the table views and releases the relation listeners. */
    @Override
    public void close() {
        masterChangingListeners.clear();
        masterChangedListeners.clear();
        super.close();
    }
}
