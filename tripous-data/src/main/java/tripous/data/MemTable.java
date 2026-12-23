/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.function.Consumer;
import java.util.Objects;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/** An in-memory table with a dedicated view for data entry and detail relations. */
public final class MemTable extends DataTable implements IRowProvider, IRowProviderHost {
    /** Describes a change to the detail table's parent. */
    public record MasterChangedArgs(MemTable detail, MemTable previousMaster, MemTable newMaster) {
    }

    private final List<Consumer<DataView.PositionChangedArgs>> currentRowListeners = new ArrayList<>();
    private final List<Consumer<MasterChangedArgs>> masterChangingListeners = new ArrayList<>();
    private final List<Consumer<MasterChangedArgs>> masterChangedListeners = new ArrayList<>();
    private static final AtomicLong tableNumbers = new AtomicLong();
    private final DataView dataView;
    private final TableSqls sqls = new TableSqls();
    private final DetailList details;
    private MemTable master;
    private int eventsDisableCount;
    private int localDataLoadCount;
    private int dataLoadCount;
    private MasterChangedArgs pendingMasterChange;
    private boolean autoGenerateGuidKeys = true;
    private DataColumn<?> colAutoInc;
    private long nextTemporaryKey = -1;
    /** Explicit column references, or null to resolve the declared field names on demand. */
    private RelationColumns explicitRelation;

    private final List<String> keyFields = new ArrayList<>(List.of("Id"));
    private final List<String> keyFieldsView = Collections.unmodifiableList(keyFields);
    private final List<String> masterFields = new ArrayList<>(List.of("Id"));
    private final List<String> masterFieldsView = Collections.unmodifiableList(masterFields);
    private final List<String> detailFields = new ArrayList<>();
    private final List<String> detailFieldsView = Collections.unmodifiableList(detailFields);
    private String masterTableName = "";
    private String userRowFilter = "";
    private String detailRowFilter = "";

    //  ● Private methods
    /** Replaces a field list in place so existing read-only views stay live. */
    private static boolean replaceFields(List<String> target, List<String> source) {
        var names = List.copyOf(source);
        if (names.isEmpty() || names.stream().anyMatch(String::isBlank)) {
            throw new IllegalArgumentException("Expected nonblank field names");
        }
        return updateFields(target, names);
    }
    /** Updates a live field list, including an incomplete mapping during staged setup. */
    private static boolean updateFields(List<String> target, List<String> names) {
        if (target.equals(names)) {
            return false;
        }
        target.clear();
        target.addAll(names);
        return true;
    }
    /** Builds one condition for the view and for unfiltered child lookup. */
    private static String createRelationFilter(DataRow masterRow, RelationColumns relation) {
        var parts = new ArrayList<String>();
        for (int i = 0; i < relation.child().size(); i++) {
            String name = relation.child().get(i).name().replace("\\", "\\\\").replace("]", "\\]");
            Object value = masterRow.get(relation.parent().get(i));
            String condition = switch (value) {
                case null -> " IS NULL";
                case String text -> " = '" + text.replace("'", "''") + "'";
                default -> " = " + value;
            };
            parts.add("[" + name + "]" + condition);
        }
        return String.join(" AND ", parts);
    }
    /** Deletes descendants using the mappings checked before the first row change. */
    private void deleteValidatedDetailRows(DataRow row, Map<MemTable, RelationColumns> relations) {
        for (var tblDetail : details.tables()) {
            var filter = createRelationFilter(row, relations.get(tblDetail));
            for (var child : tblDetail.selectRows(filter)) {
                if (tblDetail.rows().contains(child)) {
                    tblDetail.deleteValidatedDetailRows(child, relations);
                    tblDetail.deleteRow(child);
                }
            }
        }
    }
    /** Combines trimmed expressions while preserving the original property values. */
    private void applyRowFilters(String detailFilter, String userFilter, boolean canVeto) {
        String detail = detailFilter.strip();
        String user = userFilter.strip();
        String combined = detail.isEmpty() ? user : user.isEmpty() ? detail : "(" + detail + ") AND (" + user + ")";
        dataView().applyRowFilter(combined, canVeto, () -> {
            detailRowFilter = detailFilter;
            userRowFilter = userFilter;
        });
    }

    /** Adds this subtree in master-first depth-first order. */
    private void appendTree(List<MemTable> tables) {
        tables.add(this);
        for (MemTable detail : details.tables()) {
            detail.appendTree(tables);
        }
    }

    /** Generates missing keys without replacing any value inherited from the master. */
    private void initializeRowKey(DataRow row, List<DataColumn<?>> inherited) {
        if (keyFields().size() != 1) {
            return;
        }
        var col = keyFieldColumn();
        if (col == null || inherited.contains(col)) {
            return;
        }
        Object value = row.get(col);
        if (autoGenerateGuidKeys && col.type() == String.class
                && (col.maxLength() == -1 || col.maxLength() >= 40)
                && (value == null || ((String) value).isBlank())) {
            row.set(col.name(), genId());
        } else if (col == colAutoInc && value == null) {
            row.set(col.name(), takeTemporaryKey(col));
        }
    }
    /** Allocates a descending negative key that is free in the current and original row versions. */
    private Number takeTemporaryKey(DataColumn<?> col) {
        long minimum = col.type() == Integer.class ? Integer.MIN_VALUE : Long.MIN_VALUE;
        var active = rows();
        var deleted = deletedRows();
        while (nextTemporaryKey < 0 && nextTemporaryKey >= minimum) {
            long next = nextTemporaryKey;
            nextTemporaryKey = next == Long.MIN_VALUE ? 0 : next - 1;
            Number candidate;
            if (col.type() == Integer.class) {
                candidate = Integer.valueOf((int) next);
            } else {
                candidate = Long.valueOf(next);
            }
            boolean used = active.stream().anyMatch(row -> Objects.equals(row.get(col), candidate)
                    || row.state() != DataRowState.Added && Objects.equals(row.getOriginal(col), candidate))
                    || deleted.stream().anyMatch(row -> Objects.equals(row.getOriginal(col), candidate));
            if (!used) {
                return candidate;
            }
        }
        throw new IllegalStateException("Temporary key range exhausted for column '" + col.name() + "'.");
    }
    /** Copies key generation settings onto the destination's column instances. */
    private void copyKeyGeneration(MemTable source) {
        autoGenerateGuidKeys = source.autoGenerateGuidKeys;
        colAutoInc = source.colAutoInc != null && source.containsColumn(source.colAutoInc)
                ? findColumn(source.colAutoInc.name()) : null;
        nextTemporaryKey = source.nextTemporaryKey;
    }

    /** Rebinds explicit columns to copied tables and leaves named mappings deferred. */
    private RelationColumns copyRelation(MemTable tblParent, MemTable tblChild) {
        if (explicitRelation == null) {
            return null;
        }
        return new RelationColumns(tblParent.getColumns(explicitRelation.parent().stream()
                .map(DataColumn::name).toArray(String[]::new)), tblChild.getColumns(explicitRelation.child().stream()
                .map(DataColumn::name).toArray(String[]::new)));
    }
    /** Copies the table contents and metadata without modifying its detail relations. */
    private void copySingleTableFrom(MemTable source) {
        assign(source);
        copyKeyGeneration(source);
        sqls.assignFrom(source.sqls);
    }
    /** Prepares an independent subtree before changing the destination. */
    private static MemTable prepareCopy(MemTable source, boolean includeDetails, boolean inherited) {
        var copy = new MemTable();
        copy.copySingleTableFrom(source);
        copy.details.copyActivationFrom(source.details, inherited);
        if (includeDetails) {
            for (MemTable detail : source.details.tables()) {
                MemTable detailCopy = prepareCopy(detail, true, source.detailsActive());
                // Activate the copy using its own master without changing the source.
                copy.details.add(detailCopy, detail.copyRelation(copy, detailCopy));
            }
        }
        return copy;
    }

    /** Forwards row changes and explicit updates, keeping position-only changes on the view. */
    private void notifyCurrentRowChanged(DataView.PositionChangedArgs args) {
        if (args.previousRow() != args.row() || args.previousPosition() == args.position()) {
            List.copyOf(currentRowListeners).forEach(listener -> listener.accept(args));
        }
    }

    //  ● Construction
    /** Creates a table with a dedicated work view. */
    public MemTable() {
        this(nextTableName());
    }
    /** Creates a table with the supplied name and a dedicated work view. */
    public MemTable(String name) {
        super(Locale.ROOT);
        setName(name);
        dataView = createDataView();
        dataView.deferNotificationsInBatch();
        dataView.addPositionListener(this::notifyCurrentRowChanged);
        details = new DetailList(this);
    }

    //  ● Table names
    /** Returns the next automatically generated table name. */
    public static String nextTableName() {
        return "Table_" + tableNumbers.incrementAndGet();
    }

    //  ● Key generation
    /** Returns an uppercase UUID without braces. */
    public static String genId() {
        return genId(false);
    }
    /** Returns an uppercase UUID, optionally enclosed in braces. */
    public static String genId(boolean useBrackets) {
        String id = UUID.randomUUID().toString().toUpperCase(Locale.ROOT);
        return useBrackets ? "{" + id + "}" : id;
    }

    //  ● Table contents
    /** Reports whether the table has neither active rows nor pending deletions. */
    public boolean isEmpty() {
        return rowCount() == 0 && deletedRows().isEmpty();
    }

    //  ● SQL metadata
    /** Returns the SQL statements and display labels associated with this table. */
    public TableSqls sqls() {
        return sqls;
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
    @Override
    public DataRow currentRow() {
        return dataView().current();
    }
    /** Selects a visible row or clears the work selection when given null. */
    public void setCurrentRow(DataRow row) {
        if (row != null && (row.table() != this || row.state() == DataRowState.Deleted
                || row.state() == DataRowState.Detached)) {
            row = null;
        }
        trySetCurrentRow(row);
    }
    /** Returns whether the work view accepted the row, leaving hidden or invalid rows unselected. */
    public boolean trySetCurrentRow(DataRow row) {
        return dataView().trySelect(row);
    }
    /** Selects the first visible work row and notifies even if it is already current. */
    @Override
    public void updateCurrentRow() {
        DataView view = dataView();
        List<DataRow> visible = view.rows();
        view.select(visible.isEmpty() ? null : visible.getFirst(), true);
    }
    /** Clears the work selection and notifies even if it was already empty. */
    public void setCurrentRowToNull() {
        dataView().select(null, true);
    }

    //  ● Work-view filters
    /** Returns the application filter as supplied, before combining it with the relation. */
    public String userRowFilter() {
        return userRowFilter;
    }
    /** Applies the application filter within the current master relation. */
    public void setUserRowFilter(String value) {
        String filter = Objects.requireNonNullElse(value, "");
        if (!userRowFilter.equals(filter)) {
            applyRowFilters(detailRowFilter, filter, true);
        }
    }
    /** Returns the restriction normally supplied by the active master relation. */
    public String detailRowFilter() {
        return detailRowFilter;
    }
    /** Replaces the detail restriction while preserving the application filter. */
    public void setDetailRowFilter(String value) {
        String filter = Objects.requireNonNullElse(value, "");
        if (!detailRowFilter.equals(filter)) {
            applyRowFilters(filter, userRowFilter, true);
        }
    }
    /** A committed master change must never leave the old branch visible after a detail veto. */
    void applyMasterFilter(String filter) {
        if (!detailRowFilter.equals(filter)) {
            applyRowFilters(filter, userRowFilter, false);
        } else if (currentRow() == null && !dataView.rows().isEmpty()) {
            dataView.first();
        }
    }
    /** Reconciles the filter on notification, explicit refresh or completion of an item-tree load. */
    void updateFromMaster(boolean automatic) {
        if (master == null || (automatic && (isLoadingData() || !master.detailsActive()))) {
            return;
        }
        var relation = resolveRelation(master, explicitRelation, null);
        var row = master.currentRow();
        String filter = row == null ? "1 = 0" : createRelationFilter(row, relation);
        // A comparison setting change alone can publish a view notification without changing the key.
        if (automatic && detailRowFilter.equals(filter) && (currentRow() != null || dataView.rows().isEmpty())) {
            return;
        }
        checkComparison(master, master, relation);
        applyMasterFilter(filter);
    }
    /** Follows the current master without changing its selection or the application filter. */
    public void masterRowChanged() {
        if (master != null && !isLoadingData()) {
            if (master.detailsActive()) {
                updateFromMaster(false);
            } else {
                applyMasterFilter("");
            }
        }
    }
    /** Discards both criteria with the schema to which they belonged. */
    @Override
    void resetRowFilters() {
        super.resetRowFilters();
        detailRowFilter = "";
        userRowFilter = "";
    }

    //  ● Master-detail relations
    /** Returns the detail relations owned by this table. */
    public DetailList details() {
        return details;
    }
    /** Attaches a direct detail using its declared relation fields. */
    public void addDetail(MemTable tblDetail) {
        details.add(tblDetail);
    }
    /** Disconnects a direct detail or throws if it does not belong to this master. */
    public void removeDetail(MemTable tblDetail) {
        Objects.requireNonNull(tblDetail, "tblDetail");
        if (!details.remove(tblDetail)) {
            throw new IllegalStateException("The table is not a detail of this master.");
        }
    }
    /** Returns an immutable snapshot of the direct details in registration order. */
    public List<MemTable> getDetails() {
        return details.tables();
    }
    /** Returns the master table if this table is registered as a detail. */
    public MemTable master() {
        return master;
    }
    /** Ordered key pairs for one master-detail relationship. */
    record RelationColumns(List<DataColumn<?>> parent, List<DataColumn<?>> child) {
    }
    /** Records the parent without requiring either table to have a complete schema. */
    void attachToMaster(MemTable master, RelationColumns relation) {
        this.master = master;
        explicitRelation = relation;
    }
    /** Resolves the current mapping even when the work view is not filtered. */
    RelationColumns relationColumns() {
        if (master == null) {
            throw new IllegalStateException("Table '" + name() + "' has no master.");
        }
        return resolveRelation(master, explicitRelation, master);
    }
    /** Returns the column pair supplied at attachment, or null for a named mapping. */
    RelationColumns explicitRelation() {
        return explicitRelation;
    }
    /** Checks the mapping against the effective parent. A null comparison source
     * defers the comparison check until the relation is used.
     */
    RelationColumns resolveRelation(MemTable tblParent, RelationColumns relation, MemTable tblComparison) {
        if (relation == null) {
            if (detailFields.size() != masterFields.size() || detailFields.stream().anyMatch(String::isBlank)) {
                throw new IllegalStateException("Incomplete master-detail field mapping for '" + name() + "'.");
            }
            try {
                relation = new RelationColumns(tblParent.getColumns(masterFields.toArray(String[]::new)),
                        getColumns(detailFields.toArray(String[]::new)));
            } catch (NoSuchElementException ex) {
                throw new IllegalStateException("Invalid relation for '" + name() + "': " + ex.getMessage(), ex);
            }
        }
        var parents = relation.parent();
        var children = relation.child();
        if (parents.isEmpty() || parents.size() != children.size()
                || java.util.Set.copyOf(parents).size() != parents.size()
                || java.util.Set.copyOf(children).size() != children.size()) {
            throw new IllegalStateException("Invalid master-detail field mapping for '" + name() + "'.");
        }
        for (int i = 0; i < parents.size(); i++) {
            var parent = parents.get(i);
            var child = children.get(i);
            if (!tblParent.containsColumn(parent) || !containsColumn(child) || parent.type() != child.type()) {
                throw new IllegalStateException("Table '" + name() + "' has incompatible relation columns '"
                        + parent.name() + "' and '" + child.name() + "'.");
            }
            if (!isSupportedRelationFieldType(parent.type())) {
                throw new IllegalStateException("Unsupported relation field type for '" + parent.name()
                        + "': " + parent.type().getTypeName());
            }
        }
        checkComparison(tblParent, tblComparison, relation);
        return relation;
    }
    /** Checks string components against the current or projected parent settings. */
    private void checkComparison(MemTable tblParent, MemTable tblComparison, RelationColumns relation) {
        if (tblComparison != null && (caseSensitive() != tblComparison.caseSensitive()
                || !locale().equals(tblComparison.locale()))
                && relation.parent().stream().anyMatch(col -> col.type() == String.class)) {
            throw new IllegalStateException("String relation from '" + tblParent.name() + "' to '" + name()
                    + "' requires matching Locale and CaseSensitive. Deactivate and reactivate the affected levels.");
        }
    }
    /** Connects the work view to the current columns after subtree validation. */
    void activateRelation() {
        var relation = relationColumns();
        dataView().linkMaster(master.dataView(), relation.parent(), relation.child(), this);
    }

    /** Publishes the proposed parent change while the old relation is still in effect. */
    void notifyMasterChanging(MasterChangedArgs args) {
        if (!isBatch()) {
            List.copyOf(masterChangingListeners).forEach(listener -> listener.accept(args));
        }
    }
    /** Publishes the parent change after the work view has synchronized. */
    void notifyMasterChanged(MasterChangedArgs args) {
        if (isBatch()) {
            if (pendingMasterChange == null) {
                pendingMasterChange = args;
            }
        } else {
            List.copyOf(masterChangedListeners).forEach(listener -> listener.accept(args));
        }
    }
    /** Reports whether this table's details follow its current work row. */
    public boolean detailsActive() {
        return details.active();
    }
    /** Acquires or releases one activation level for the detail relationships. */
    public void setDetailsActive(boolean active) {
        details.setActive(active);
    }
    /** Selects the first visible work row and refreshes the active detail views. */
    public void refreshDetails() {
        updateCurrentRow();
    }
    /** Returns whether the type can participate in a MemTable relation. */
    static boolean isSupportedRelationFieldType(Class<?> type) {
        return type == String.class || type == Byte.class || type == Short.class
                || type == Integer.class || type == Long.class;
    }
    /** Returns the actual master column registered for a single-field detail relation. */
    DataColumn<?> relationMasterColumn() {
        var columns = relationColumns().parent();
        if (columns.size() != 1) {
            throw new IllegalStateException("Table '" + name() + "' requires a single master-detail field pair.");
        }
        return columns.getFirst();
    }
    /** Returns the actual detail column registered for a single-field detail relation. */
    DataColumn<?> relationDetailColumn() {
        var columns = relationColumns().child();
        if (columns.size() != 1) {
            throw new IllegalStateException("Table '" + name() + "' requires a single master-detail field pair.");
        }
        return columns.getFirst();
    }
    /** Checks this detail's current column mapping and throws if it is invalid. */
    public void validateRelationSchema() {
        relationColumns();
    }

    //  ● Relation removal
    /** Drops the parent mapping and removes the master restriction from the work view. */
    void detachFromMaster() {
        master = null;
        explicitRelation = null;
        if (!isClosed()) {
            dataView.clearMasterSource();
            if (!detailRowFilter.isEmpty()) {
                applyMasterFilter("");
            }
        }
    }

    //  ● Key and relation fields
    /** Returns the name of the key column. */
    public String keyField() {
        return keyFields.getFirst();
    }
    /** Sets the key column name. A blank name restores the default. */
    public void setKeyField(String name) {
        String newKey = name == null || name.isBlank() ? "Id" : name;
        if (!keyField().equals(newKey)) {
            keyFields.set(0, newKey);
            changed();
        }
    }
    /** Returns a live read-only view of the key fields in key order. */
    public List<String> keyFields() {
        return keyFieldsView;
    }
    /** Replaces the key fields, including the first field used by the single-field API. */
    public void setKeyFields(List<String> fields) {
        if (replaceFields(keyFields, fields)) {
            changed();
        }
    }
    /** Returns the key column index, or -1 if the column is absent. */
    public int keyFieldIndex() {
        return indexOfColumn(keyField());
    }
    /** Returns the key column, or null if the column is absent. */
    public DataColumn<?> keyFieldColumn() {
        return findColumn(keyField());
    }
    /** Returns the field name used on the master side of a relation. */
    public String masterField() {
        return masterFields.getFirst();
    }
    /** Sets the master field name. A blank name restores the default. */
    public void setMasterField(String name) {
        String field = name == null || name.isBlank() ? "Id" : name;
        if (!masterField().equals(field)) {
            masterFields.set(0, field);
            changed();
        }
    }
    /** Returns a live read-only view of the master fields in key order. */
    public List<String> masterFields() {
        return masterFieldsView;
    }
    /** Replaces the master fields, including the first field used by the single-field API. */
    public void setMasterFields(List<String> fields) {
        if (replaceFields(masterFields, fields)) {
            changed();
        }
    }
    /** Returns the first explicit detail field or an empty string when unassigned. */
    public String detailField() {
        return detailFields.isEmpty() ? "" : detailFields.getFirst();
    }
    /** Sets only the first detail field, leaving any other components in place. */
    public void setDetailField(String name) {
        String field = Objects.requireNonNullElse(name, "");
        if (detailFields.isEmpty()) {
            if (field.isBlank()) {
                return;
            }
            detailFields.add(field);
        } else if (!detailField().equals(field)) {
            detailFields.set(0, field);
        } else {
            return;
        }
        changed();
    }
    /** Returns a live read-only view of the explicitly declared detail fields. */
    public List<String> detailFields() {
        return detailFieldsView;
    }
    /** Replaces the detail fields. Null clears the mapping. Completeness is checked on use. */
    public void setDetailFields(List<String> fields) {
        var names = fields == null ? List.<String>of()
                : fields.stream().map(field -> Objects.requireNonNullElse(field, "")).toList();
        if (updateFields(detailFields, names)) {
            changed();
        }
    }
    /** Returns the name of the master table. */
    public String masterTableName() {
        return masterTableName;
    }
    /** Sets the name of the master table. */
    public void setMasterTableName(String name) {
        String tableName = Objects.requireNonNullElse(name, "");
        if (!masterTableName.equals(tableName)) {
            masterTableName = tableName;
            changed();
        }
    }
    /** Returns the first active row matching the configured key value. */
    public DataRow findRowByKey(Object keyValue) {
        return findRow(keyField(), keyValue);
    }

    //  ● Key generation
    /** Reports whether missing eligible string keys receive uppercase GUID values. */
    public boolean autoGenerateGuidKeys() {
        return autoGenerateGuidKeys;
    }
    /** Enables or disables GUID generation for a single eligible string key. */
    public void setAutoGenerateGuidKeys(boolean enabled) {
        autoGenerateGuidKeys = enabled;
    }
    /** Starts descending temporary keys for a single Integer or Long key column. */
    public void initializeAutoInc() {
        if (keyFields().size() != 1) {
            return;
        }
        var col = keyFieldColumn();
        if (col == null) {
            throw new IllegalStateException("Table '" + name() + "' has no key column '" + keyField() + "'.");
        }
        if (col != colAutoInc && (col.type() == Integer.class || col.type() == Long.class)) {
            colAutoInc = col;
            nextTemporaryKey = -1;
        }
    }

    //  ● Row creation
    /** Adds a row with default values and selects it when its work view shows it. */
    public DataRow addNewRow() {
        return addEmptyRow();
    }
    /** Attaches a new row and selects it when its work view shows it. */
    @Override
    public DataRow addRow(DataRow row) {
        DataView view = dataView();
        return addRow(row, isLoadingData() ? null : () -> view.selectNewRowOnRefresh(row));
    }
    /** Selects a visible import without generating keys or assigning the current master's values. */
    @Override
    void onRowImported(DataRow row) {
        boolean active = row.state() != DataRowState.Deleted && !isLoadingData();
        if (active) {
            dataView().selectNewRowOnRefresh(row);
        }
        boolean notify = active && !isBatch() && row.state() != DataRowState.Added;
        super.onRowImported(row);
        if (notify) {
            notifyOperation(DataTableEvent.Kind.NewRowAdded, row, null, null, null);
        }
    }
    /** Clears the work selection before publishing detached-row creation, subject to editor validation. */
    @Override
    protected void onNewRowAdding(DataRow row) {
        if (!isLoadingData()) {
            trySetCurrentRow(null);
            super.onNewRowAdding(row);
        }
    }
    /** Publishes new-row completion after the table and work view have processed the insertion. */
    @Override
    protected void onRowAdded(DataRow row) {
        boolean newRow = row.state() == DataRowState.Added && !isLoadingData() && !isBatch();
        super.onRowAdded(row);
        if (newRow) {
            notifyOperation(DataTableEvent.Kind.NewRowAdded, row, null, null, null);
        }
    }
    /** Assigns the master's current key before publishing a new detail row. */
    @Override
    void applyNewRowContext(DataRow row) {
        if (isLoadingData()) {
            return;
        }
        if (master == null) {
            initializeRowKey(row, List.of());
            return;
        }
        DataRow parent = master.currentRow();
        if (parent == null) {
            throw new IllegalStateException("Select a master row with a key before adding a detail row");
        }
        var relation = relationColumns();
        var detailKeys = relation.child();
        var key = relation.parent().stream().map(parent::get).toList();
        if (key.contains(null)) {
            throw new IllegalStateException("Select a master row with a complete key before adding a detail row");
        }
        for (int i = 0; i < detailKeys.size(); i++) {
            row.set(detailKeys.get(i).name(), key.get(i));
        }
        initializeRowKey(row, detailKeys);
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
        return selectRows(createRelationFilter(masterRow, relationColumns()));
    }
    /** Checks the whole subtree before deleting descendants from the deepest details upward. */
    public void deleteDetailRows(DataRow row) {
        Objects.requireNonNull(row, "row");
        if (row.table() != this || !rows().contains(row)) {
            throw new IllegalArgumentException("Expected an active row of this table");
        }
        var relations = new IdentityHashMap<MemTable, RelationColumns>();
        for (var tbl : getTreeAsFlatList()) {
            if (tbl != this) {
                relations.put(tbl, tbl.relationColumns());
            }
        }
        deleteValidatedDetailRows(row, relations);
    }

    //  ● Row providers
    /** Reports whether this table or a direct detail has the given name. */
    @Override
    public boolean rowProviderExists(String name) {
        return findRowProvider(name) != null;
    }
    /** Finds this table or a direct detail by name, ignoring case. */
    @Override
    public IRowProvider findRowProvider(String name) {
        return name().equalsIgnoreCase(name) ? this : details.find(name);
    }
    /** Returns this table or a named direct detail, or throws if absent. */
    @Override
    public IRowProvider getRowProvider(String name) {
        IRowProvider provider = findRowProvider(name);
        if (provider == null) {
            throw new NoSuchElementException("Row provider not found: " + name);
        }
        return provider;
    }
    /** Returns a read-only snapshot of the direct detail providers. */
    @Override
    public List<IRowProvider> rowProviders() {
        return List.copyOf(details.tables());
    }

    //  ● Tree traversal
    /** Reports whether this table has a master. */
    public boolean isDetail() {
        return master != null;
    }
    /** Returns the number of master links between this table and the root. */
    public int level() {
        return master == null ? 0 : master.level() + 1;
    }
    /** Returns this table followed by its descendants in depth-first registration order. */
    public List<MemTable> getTreeAsFlatList() {
        var tables = new ArrayList<MemTable>();
        appendTree(tables);
        return tables;
    }

    //  ● Copying
    /** Creates a standalone MemTable with the same schema and key fields. */
    @Override
    public MemTable clone() {
        var tbl = new MemTable();
        tbl.assignSchema(this);
        return tbl;
    }
    /** Copies the schema and key metadata supplied by another MemTable. */
    @Override
    public void assignSchema(DataTable tblSource) {
        if (!(tblSource instanceof MemTable source)) {
            super.assignSchema(tblSource);
            return;
        }
        beginBatch();
        try {
            super.assignSchema(source);
            replaceFields(keyFields, source.keyFields);
            replaceFields(masterFields, source.masterFields);
            updateFields(detailFields, source.detailFields);
            masterTableName = source.masterTableName;
        } finally {
            endBatch();
        }
    }
    /** Copies this table's rows, schema, and metadata into a standalone MemTable. */
    @Override
    public MemTable copy() {
        return prepareCopy(this, false, false);
    }
    /** Replaces this table with a copy of the source and its detail tree. */
    public void copyFrom(MemTable source) {
        copyFrom(source, true);
    }
    /** Replaces this table and optionally copies the source's detail tree. */
    public void copyFrom(MemTable source, boolean includeDetails) {
        Objects.requireNonNull(source, "source");
        dataView();
        source.dataView();
        if (master != null) {
            throw new IllegalStateException("Copy requires a target without a master table");
        }
        if (getTreeAsFlatList().contains(source)) {
            throw new IllegalArgumentException("The source cannot be the target or one of its details");
        }
        if (dataSet() != null) {
            dataSet().validateTableName(this, source.name());
        }

        try (MemTable prepared = prepareCopy(source, includeDetails, false)) {
            for (MemTable detail : details.tables()) {
                details.remove(detail);
            }
            dataView.resetForCopy();
            copySingleTableFrom(prepared);
            details.copyActivationFrom(prepared.details, false);
            for (MemTable detail : prepared.details.tables()) {
                var relation = detail.copyRelation(this, detail);
                prepared.details.remove(detail);
                details.add(detail, relation);
            }
        }
    }

    //  ● Column lookup
    /** Returns the requested columns in order, ignoring case and throwing for missing names. */
    public List<DataColumn<?>> getColumns(String... names) {
        if (names == null || names.length == 0) {
            throw new IllegalArgumentException("At least one column name is required.");
        }
        var result = new ArrayList<DataColumn<?>>(names.length);
        for (String name : names) {
            var col = findColumn(name);
            if (col == null) {
                throw new NoSuchElementException("Table '" + name() + "': column '" + name + "' was not found.");
            }
            result.add(col);
        }
        return List.copyOf(result);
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
                try {
                    table.validateRelationSchema();
                } catch (IllegalStateException ex) {
                    errors.add(ex.getMessage());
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

    //  ● Tree data loading
    /** Reports whether this table is loading data locally or through an ancestor. */
    public boolean isLoadingData() {
        return dataLoadCount > 0;
    }
    /** Defers data constraints only while this table participates in a load. */
    @Override
    boolean defersDataConstraints() {
        return isLoadingData();
    }
    /** Starts a nested load throughout this subtree. Pair with endDataLoad in finally. */
    public void beginDataLoad() {
        var tables = getTreeAsFlatList();
        setEventsDisabled(true);
        localDataLoadCount++;
        tables.forEach(tbl -> tbl.dataLoadCount++);
    }
    /** Reconciles work views in tree order before releasing the load's notification suspension. */
    public void endDataLoad() {
        if (localDataLoadCount == 0) {
            throw new IllegalStateException("endDataLoad requires a matching beginDataLoad");
        }
        var tables = getTreeAsFlatList();
        localDataLoadCount--;
        RuntimeException failure = null;
        try {
            for (MemTable tbl : tables) {
                if (tbl.dataLoadCount == 1) {
                    try {
                        tbl.checkLoadedDataConstraints();
                    } catch (NoNullAllowedException | IllegalArgumentException ex) {
                        RuntimeException constraintFailure;
                        if (ex instanceof NoNullAllowedException missing) {
                            missing.data().put("table", tbl.name());
                            constraintFailure = missing;
                        } else {
                            constraintFailure = new IllegalArgumentException(
                                    "Table '" + tbl.name() + "': " + ex.getMessage(), ex);
                        }
                        if (failure == null) {
                            failure = constraintFailure;
                        } else {
                            failure.addSuppressed(constraintFailure);
                        }
                    }
                }
            }
            for (MemTable tbl : tables) {
                if (tbl.dataLoadCount == 1) {
                    if (tbl.master != null && tbl.master.detailsActive()) {
                        tbl.updateFromMaster(false);
                    }
                    tbl.dataView.refresh();
                }
            }
        } finally {
            tables.forEach(tbl -> tbl.dataLoadCount--);
            setEventsDisabled(false);
        }
        if (failure != null) {
            throw failure;
        }
    }

    //  ● Tree event suspension
    /** Reports whether this table is under a local or inherited tree suspension. */
    public boolean eventsDisabled() {
        return eventsDisableCount > 0;
    }
    /**
     * Acquires or releases one local level of event suspension throughout the subtree.
     * Work views track edits during suspension. Bulk loads reconcile them at endDataLoad.
     */
    public void setEventsDisabled(boolean disabled) {
        if (disabled) {
            adjustEventSuspension(1);
        } else if (eventsDisableCount > (master == null ? 0 : master.eventsDisableCount())) {
            adjustEventSuspension(-1);
        }
    }
    /** Returns the number of suspension levels inherited by newly attached details. */
    int eventsDisableCount() {
        return eventsDisableCount;
    }
    /** Keep the work selection available to subsequent edits while ordinary listeners are deferred. */
    @Override
    void changed(DataTableEvent event) {
        super.changed(event);
        if (eventsDisabled() && !isLoadingData()) {
            dataView.refresh();
        }
    }
    /** Adjusts the suspension levels contributed by this table or an ancestor. */
    void adjustEventSuspension(int levels) {
        var children = details.tables();
        if (levels > 0) {
            eventsDisableCount += levels;
            for (int i = 0; i < levels; i++) {
                beginBatch();
            }
            children.forEach(detail -> detail.adjustEventSuspension(levels));
        } else if (levels < 0) {
            if (eventsDisableCount == -levels) {
                synchronizeBatchedViews();
            }
            eventsDisableCount += levels;
            try {
                for (int i = 0; i < -levels; i++) {
                    endBatch();
                }
            } finally {
                children.forEach(detail -> detail.adjustEventSuspension(levels));
            }
        }
    }
    /** Rebuilds the work views of dirty tables while public notifications are still deferred. */
    private void synchronizeBatchedViews() {
        if (hasPendingBatchChanges()) {
            dataView.refresh();
        }
        details.tables().forEach(MemTable::synchronizeBatchedViews);
    }
    /** Releases deferred work-view and relation notifications at the outermost batch boundary. */
    @Override
    public void endBatch() {
        super.endBatch();
        if (!isBatch()) {
            dataView.flushBatchNotifications();
            if (pendingMasterChange != null) {
                var previous = pendingMasterChange.previousMaster();
                pendingMasterChange = null;
                if (previous != master) {
                    notifyMasterChanged(new MasterChangedArgs(this, previous, master));
                }
            }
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
    /** Registers a listener for the work view's current row. */
    @Override
    public void addCurrentRowChangedListener(Consumer<DataView.PositionChangedArgs> listener) {
        dataView();
        currentRowListeners.add(Objects.requireNonNull(listener, "listener"));
    }
    /** Removes a listener for the work view's current row. */
    @Override
    public void removeCurrentRowChangedListener(Consumer<DataView.PositionChangedArgs> listener) {
        currentRowListeners.remove(listener);
    }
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
        currentRowListeners.clear();
        masterChangingListeners.clear();
        masterChangedListeners.clear();
        super.close();
    }
}
