/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.BaseDef;
import tripous.DefList;
import tripous.JsonIgnore;
import tripous.JsonProperty;
import tripous.Texts;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;

/** Defines the fields, detail tables and lookup joins of an application table. */
public class TableDef extends BaseDef {
    /** A field and the table that declares it. */
    public record FieldMatch(TableDef table, FieldDef field) {
    }
    /** Fields linking a master to a direct detail. Either field may still be missing. */
    record RelationFields(FieldDef master, FieldDef detail) {
    }
    /** One joined column shared by the working schema and the SELECT list. */
    private record JoinProjection(FieldDef field, String columnName, String sql) {
    }
    /** Collects projections and their required joins in declaration order. */
    private record JoinPlan(List<JoinProjection> projections, List<String> clauses) {
    }

    private final DefList<FieldDef> fields = new DefList<>(FieldDef.class);
    private final DefList<TableDef> details = new DefList<>(TableDef.class);
    private final DefList<TableDef> joins = new DefList<>(TableDef.class);
    private final List<String> fieldGroups = new ArrayList<>();
    private ModuleDef moduleDef;
    private TableDef owner;
    private TableDef master;
    private String alias;
    private String keyField = "Id";
    private String masterField;
    private String detailField;
    private boolean isOneToOne;
    private boolean isUiVisible = true;

    //  ● Private methods
    /** Tests optional descriptor text. */
    private static boolean blank(String text) {
        return text == null || text.isBlank();
    }
    /** Returns the default key flags before adding UI protection. */
    static EnumSet<FieldFlags> keyFlags() {
        return EnumSet.of(FieldFlags.Required, FieldFlags.Hidden);
    }
    /** Tests the three supported primary key types. */
    private static boolean keyType(DataFieldType type) {
        return type == DataFieldType.String || type == DataFieldType.Integer || type == DataFieldType.Int64;
    }
    /** Keeps relation types limited to strings and 32-bit or 64-bit integers. */
    private static Class<?> relationType(FieldDef field) {
        return switch (field.dataType()) {
            case String, TextBlob, Integer, Boolean, Int64 -> field.dataType().getJavaType();
            default -> throw new UnsupportedOperationException("Unsupported relation field: " + field.name());
        };
    }
    /** Uses the conventional Id when a detail omits its master field. */
    private static String getMasterRelationFieldName(TableDef detail) {
        return blank(detail.masterField()) ? "Id" : detail.masterField();
    }
    /** Requires an explicit child column even when it has the same name as the key. */
    private void requireDetailField() {
        if (blank(detailField)) {
            throw new IllegalStateException("Detail table '" + name() + "' requires an explicit DetailField.");
        }
    }
    /** Rejects cycles and shared instances before traversing or changing runtime links. */
    private void checkTopology() {
        var seen = Collections.newSetFromMap(new IdentityHashMap<TableDef, Boolean>());
        var pending = new ArrayDeque<TableDef>();
        pending.push(this);
        while (!pending.isEmpty()) {
            var table = pending.pop();
            if (!seen.add(table)) {
                throw new IllegalStateException("Repeated table instance in details or joins: " + table.name());
            }
            pending.addAll(table.details);
            pending.addAll(table.joins);
        }
    }
    /** Rebuilds the links of a checked tree without changing the root's parent. */
    private void linkChildren() {
        fields.forEach(field -> field.setTableDef(this));
        for (var detail : details) {
            detail.master = this;
            detail.owner = null;
            detail.moduleDef = moduleDef;
            detail.linkChildren();
        }
        for (var join : joins) {
            join.owner = this;
            join.master = null;
            join.moduleDef = moduleDef;
            join.linkChildren();
        }
    }
    /** Checks field names again because a descriptor may have been renamed after insertion. */
    private void checkFields() {
        var names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (var field : fields) {
            if (!names.add(field.name())) {
                throw new IllegalStateException("Duplicate field in " + name() + ": " + field.name());
            }
            try {
                field.checkDescriptor();
            } catch (IllegalStateException ex) {
                throw new IllegalStateException("Invalid field in table '" + name() + "': " + ex.getMessage(), ex);
            }
        }
    }
    /** Checks a master or detail table. Join names belong to a separate alias namespace. */
    private void checkTable(Set<String> names) {
        super.checkDescriptor();
        if (isDetail()) {
            requireDetailField();
        }
        DataTableDef.validateIdentifier(name());
        if (!names.add(name())) {
            throw new IllegalStateException("Repeated table name in detail tree: " + name());
        }
        if (blank(keyField) || fields.isEmpty()) {
            throw new IllegalStateException("Table '" + name() + "' requires fields and a key.");
        }
        checkFields();
        var key = findField(keyField);
        if (key == null || !key.isNativeField() || !blank(key.snapshotOf()) || !keyType(key.dataType())) {
            throw new IllegalStateException("Key '" + name() + "." + keyField
                    + "' must be a native string or integer field without a snapshot.");
        }
        joinProjections(true);
        for (var detail : details) {
            detail.checkTable(names);
            var relation = getRelationFields(detail);
            var parent = relation.master();
            var child = relation.detail();
            if (parent == null || child == null || !blank(parent.expression()) || !blank(child.expression())
                    || relationType(parent) != relationType(child)) {
                throw new IllegalStateException("Relation fields '" + name() + "." + getMasterRelationFieldName(detail)
                        + "' and '" + detail.name() + "." + detail.detailField()
                        + "' must exist, be noncomputed and have matching types.");
            }
        }
    }
    /** Collects output columns in declaration order, omitting keys and snapshot sources. */
    private JoinPlan joinProjections(boolean checkFields) {
        var aliases = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        var columns = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        var snapshots = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        aliases.add(name());
        for (var field : fields) {
            columns.add(field.name());
            if (!blank(field.snapshotOf())) {
                var source = field.getSnapshotSource();
                snapshots.add(source.alias() + "." + source.column());
            }
        }
        var result = new JoinPlan(new ArrayList<>(), new ArrayList<>());
        collectJoins(this, aliases, columns, snapshots, result, checkFields);
        return result;
    }
    /** Validates each join against its immediate parent and the entire SELECT namespace. */
    private void collectJoins(TableDef parent, Set<String> aliases, Set<String> columns,
                              Set<String> snapshots, JoinPlan result, boolean checkFields) {
        for (var join : parent.joins) {
            DataTableDef.validateIdentifier(join.name());
            DataTableDef.validateIdentifier(join.alias());
            DataTableDef.validateIdentifier(join.keyField);
            DataTableDef.validateIdentifier(join.masterField);
            if (!aliases.add(join.alias())) {
                throw new IllegalStateException("Duplicate join alias: " + join.alias());
            }
            if (join.hasDetails()) {
                throw new IllegalStateException("Join cannot own details: " + join.alias());
            }
            var key = parent.findField(join.masterField);
            if ((key == null || !key.isNativeField())
                    && !(parent != this && join.masterField.equalsIgnoreCase(parent.keyField))) {
                throw new IllegalStateException("Missing native join field: " + parent.alias() + "." + join.masterField);
            }
            if (checkFields) {
                join.checkFields();
            }
            int firstProjection = result.projections().size();
            int clauseIndex = result.clauses().size();
            for (var field : join.fields) {
                String source = join.alias() + "." + field.name();
                if (!field.isNativeField() || !blank(field.snapshotOf())) {
                    throw new IllegalStateException("Invalid join field: " + source);
                }
                if (field.name().equalsIgnoreCase(join.keyField) || snapshots.contains(source)) {
                    continue;
                }
                String column = joinColumnName(join, field);
                DataTableDef.validateIdentifier(column);
                if (!columns.add(column)) {
                    throw new IllegalStateException("Duplicate projected column: " + column);
                }
                result.projections().add(new JoinProjection(field, column, source + " as " + column));
            }
            collectJoins(join, aliases, columns, snapshots, result, checkFields);
            // A parent with no projected fields may still be needed to reach a nested join.
            if (result.projections().size() > firstProjection) {
                String parentAlias = parent == this ? name() : parent.alias();
                String source = join.name().equals(join.alias()) ? join.name() : join.name() + " " + join.alias();
                result.clauses().add(clauseIndex, "left join " + source + " on " + join.alias() + "."
                        + join.keyField + " = " + parentAlias + "." + join.masterField);
            }
        }
    }
    /** Uses the join alias as the default output prefix. */
    static String joinColumnName(TableDef join, FieldDef field) {
        return blank(field.alias()) ? join.alias() + "__" + field.name() : field.alias();
    }
    /** Searches direct joins before their descendants. */
    private TableDef findJoin(Predicate<TableDef> match) {
        for (var join : joins) {
            if (match.test(join)) {
                return join;
            }
        }
        for (var join : joins) {
            var result = join.findJoin(match);
            if (result != null) {
                return result;
            }
        }
        return null;
    }
    /** Searches fields in declaration order even before references have been rebuilt. */
    private FieldMatch findIn(String nameOrAlias, boolean joined) {
        for (var field : fields) {
            String label = joined ? joinColumnName(this, field) : field.alias();
            if (nameOrAlias.equalsIgnoreCase(field.name()) || nameOrAlias.equalsIgnoreCase(label)) {
                return new FieldMatch(this, field);
            }
        }
        for (var join : joins) {
            var match = join.findIn(nameOrAlias, true);
            if (match != null) {
                return match;
            }
        }
        return null;
    }

    /** Resolves the storage class even when local descriptor validation was skipped. */
    private static DataColumn<?> createColumn(FieldDef field, String name, boolean useDefault) {
        var type = field.dataType() == null ? null : field.dataType().getJavaType();
        if (type == null) {
            throw new IllegalStateException("Unsupported data type for field '" + field.name() + "'.");
        }
        return createTypedColumn(field, name, type, useDefault);
    }
    /** Captures the column type for the optional default without an unchecked cast. */
    private static <T> DataColumn<T> createTypedColumn(FieldDef field, String name, Class<T> type, boolean useDefault) {
        int length = type == String.class ? field.maxLength() : -1;
        T value = useDefault ? type.cast(field.parseDefaultValue()) : null;
        return new DataColumn<>(name, type, field.title(), value, length);
    }

    //  ● Construction
    /** Allows the same foreign table to be joined under different aliases. */
    public TableDef() {
        joins.setAllowDuplicateNames(true);
    }

    //  ● Schema completion
    /**
     * Appends missing fields in physical order and refreshes native column attributes in place.
     * The caller tracks inferred fields by identity. Earlier updates remain if a later column fails.
     */
    void updateFrom(DbMetaTable source, SqlStore store, Set<FieldDef> inferredFields) {
        var columns = new ArrayList<>(source.columns());
        columns.sort(Comparator.comparingInt(DbMetaColumn::ordinalPosition));
        for (var col : columns) {
            var field = findField(col.name());
            if (field == null) {
                field = addField(col.name(), store.getMetadataFieldType(col));
                inferredFields.add(field);
            }
            if (!field.isNativeField()) {
                continue;
            }
            field.setNullable(col.isNullable());
            if (field.dataType() == DataFieldType.String && col.sizeInChars() > 0) {
                field.setMaxLength(col.sizeInChars());
            }
            if (col.isIdentity() || col.isComputed()) {
                field.addFlags(FieldFlags.NoInsertUpdate);
            }
        }
    }
    /** Resolves both local fields without requiring a complete or validated table tree. */
    RelationFields getRelationFields(TableDef detail) {
        detail.requireDetailField();
        return new RelationFields(findField(getMasterRelationFieldName(detail)),
                detail.findField(detail.detailField()));
    }

    //  ● Descriptor operations
    /** Validates the complete detail tree and the joins of each table. */
    @Override
    public void checkDescriptor() {
        checkTopology();
        checkTable(new TreeSet<>(String.CASE_INSENSITIVE_ORDER));
    }
    /** Restores runtime links after JSON loading or direct edits to the lists. */
    @Override
    public void updateReferences() {
        checkTopology();
        linkChildren();
    }

    //  ● Table creation
    /** Validates the descriptor tree and builds this table. SQL and detail attachment are separate steps. */
    public MemTable createDescriptorTable() {
        checkDescriptor();
        return createWorkingTable();
    }
    /** Builds one table from a server-validated descriptor without requiring a local lookup or locator registry. */
    public MemTable createWorkingTable() {
        updateReferences();
        var tbl = new MemTable(name());
        try {
            tbl.setKeyField(keyField);
            if (!blank(masterField)) {
                tbl.setMasterField(masterField);
            }
            if (!blank(detailField())) {
                tbl.setDetailField(detailField());
            }
            for (var field : fields) {
                tbl.addColumn(createColumn(field, field.name(), true));
            }
            for (var projection : joinProjections(false).projections()) {
                tbl.addColumn(createColumn(projection.field(), projection.columnName(), false));
            }
            // Local expressions can reference later fields and projected join columns.
            for (var field : fields) {
                if (!blank(field.expression())) {
                    tbl.findColumn(field.name()).setExpression(field.expression(), field.dataType());
                }
            }
            tbl.initializeAutoInc();
            return tbl;
        } catch (RuntimeException | Error ex) {
            tbl.close();
            throw ex;
        }
    }

    //  ● SQL generation
    /**
     * Builds parameterized statements for this table without executing them.
     * Integer keys require a generator or auto-increment mode. An insert or update
     * with no writable fields has an empty statement.
     */
    public TableSqls buildSql(OidMode mode) {
        Objects.requireNonNull(mode, "mode");
        checkDescriptor();
        var key = getField(keyField);
        boolean integerKey = key.dataType() == DataFieldType.Integer || key.dataType() == DataFieldType.Int64;
        if (integerKey && mode != OidMode.Generator && mode != OidMode.AutoInc) {
            throw new IllegalStateException("Integer key field '" + keyField
                    + "' requires a generator or auto-increment mode.");
        }

        var plan = joinProjections(false);
        String qualifier = plan.clauses().isEmpty() ? "" : name() + ".";
        var columns = new ArrayList<String>();
        var insertFields = new ArrayList<String>();
        var parameters = new ArrayList<String>();
        var assignments = new ArrayList<String>();
        for (var field : fields) {
            if (!field.isNativeField()) {
                continue;
            }
            columns.add(qualifier + field.name());
            if (field.isNoInsertOrUpdate()) {
                continue;
            }
            String parameter = SqlProvider.GlobalPrefix + field.name();
            if (!(field == key && integerKey && mode == OidMode.AutoInc)) {
                insertFields.add(field.name());
                parameters.add(parameter);
            }
            if (field != key) {
                assignments.add(field.name() + " = " + parameter);
            }
        }
        plan.projections().forEach(projection -> columns.add(projection.sql()));
        String select = "select " + String.join(", ", columns) + " from " + name();
        if (!plan.clauses().isEmpty()) {
            select += " " + String.join(" ", plan.clauses());
        }
        String where = key.name() + " = " + SqlProvider.GlobalPrefix + key.name();
        // Match C# even when all declared joins were omitted as redundant.
        String selectWhere = joins.isEmpty() ? where : name() + "." + where;
        var sqls = new TableSqls();
        sqls.setSelectSql(select);
        sqls.setSelectRowSql(select + " where " + selectWhere);
        if (!insertFields.isEmpty()) {
            sqls.setInsertRowSql("insert into " + name() + " (" + String.join(", ", insertFields)
                    + ") values (" + String.join(", ", parameters) + ")");
        }
        if (!assignments.isEmpty()) {
            sqls.setUpdateRowSql("update " + name() + " set " + String.join(", ", assignments) + " where " + where);
        }
        sqls.setDeleteRowSql("delete from " + name() + " where " + where);
        return sqls;
    }

    //  ● Lookup
    /** Returns the matching join by name or alias, or null. */
    public TableDef findAnyJoinTable(String nameOrAlias) {
        checkTopology();
        return findJoin(join -> join.name().equalsIgnoreCase(nameOrAlias) || join.alias().equalsIgnoreCase(nameOrAlias));
    }
    /** Returns a direct join on the specified field, or null. */
    public TableDef findJoinTableByMasterKeyField(String fieldName) {
        return blank(fieldName) ? null : joins.stream()
                .filter(join -> fieldName.equalsIgnoreCase(join.masterField)).findFirst().orElse(null);
    }
    /** Returns the first matching join at any depth, or null. */
    public TableDef findAnyJoinTableByMasterKeyField(String fieldName) {
        checkTopology();
        return blank(fieldName) ? null : findJoin(join -> fieldName.equalsIgnoreCase(join.masterField));
    }
    /** Tests whether this table declares a field. */
    public boolean fieldExists(String name) {
        return fields.containsName(name);
    }
    /** Returns a local field or null. */
    public FieldDef findField(String name) {
        return fields.find(name);
    }
    /** Returns a local field or throws if it is missing. */
    public FieldDef getField(String name) {
        return fields.get(name);
    }
    /** Returns a local or joined field with its declaring table, or null. */
    public FieldMatch findAnyField(String nameOrAlias) {
        checkTopology();
        return blank(nameOrAlias) ? null : findIn(nameOrAlias, isJoin());
    }
    /** Returns a display title, falling back to the requested name. */
    public String findAnyFieldTitle(String nameOrAlias) {
        var match = findAnyField(nameOrAlias);
        if (match == null) {
            return nameOrAlias;
        }
        if (match.field().isTitleKeyEmpty() && (match.table().isJoin() || match.table() != this)) {
            return Texts.L(match.table().alias() + "__" + match.field().name());
        }
        return match.field().title();
    }
    /** Returns the field for an actual output column or null. */
    public FieldDef findColumnField(String columnName) {
        if (blank(columnName)) {
            return null;
        }
        var local = findField(columnName);
        if (local != null) {
            return local;
        }
        checkTopology();
        for (var projection : joinProjections(true).projections()) {
            if (columnName.equalsIgnoreCase(projection.columnName())) {
                return projection.field();
            }
        }
        return null;
    }

    //  ● Presentation
    /** Returns the bindable fields in declaration order. */
    public List<FieldDef> getBindableFields() {
        var result = new ArrayList<FieldDef>();
        for (var field : fields) {
            if (field.isBindable()) {
                result.add(field);
            }
        }
        return result;
    }
    /** Orders nonempty groups by General, declared groups, then first appearance. */
    public Map<String, List<FieldDef>> getBindableGroups() {
        var bindable = getBindableFields();
        var ranks = new TreeMap<String, Integer>(String.CASE_INSENSITIVE_ORDER);
        ranks.put(FieldDef.defaultGroup, 0);
        for (String name : fieldGroups) {
            if (!blank(name)) {
                ranks.putIfAbsent(name.strip(), ranks.size());
            }
        }
        for (var field : bindable) {
            ranks.putIfAbsent(field.group().strip(), ranks.size());
        }
        // Freeze the ordering before insertion. New, unranked names sort after declared groups.
        var order = Comparator.comparingInt((String name) -> ranks.getOrDefault(name, Integer.MAX_VALUE))
                .thenComparing(String.CASE_INSENSITIVE_ORDER);
        var result = new TreeMap<String, List<FieldDef>>(order);
        for (var field : bindable) {
            String name = ranks.ceilingKey(field.group().strip());
            result.computeIfAbsent(name, key -> new ArrayList<>()).add(field);
        }
        return result;
    }
    /** Fills default captions using explicit labels before field titles. */
    public void setupFieldsDisplayLabelsFor(DataTable tbl, Map<String, String> displayLabels) {
        var labels = new TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER);
        if (displayLabels != null) {
            labels.putAll(displayLabels);
        }
        for (var col : tbl.columns()) {
            if (blank(col.caption()) || col.name().equalsIgnoreCase(col.caption())) {
                String label = labels.get(col.name());
                col.setCaption(blank(label) ? findAnyFieldTitle(col.name()) : label);
            }
        }
    }

    //  ● Snapshots
    /** Tests whether a snapshot is supplied by a direct locator join. */
    public boolean isLocatorSnapshotField(FieldDef field) {
        if (field == null || blank(field.snapshotOf())) {
            return false;
        }
        String source = field.getSnapshotSource().alias();
        for (var item : fields) {
            if (item.isLocator()) {
                var join = findJoinTableByMasterKeyField(item.name());
                if (join != null && source.equalsIgnoreCase(join.alias())) {
                    return true;
                }
            }
        }
        return false;
    }
    /** Checks all endpoints before copying snapshots. A null lookup row clears the values. */
    public void assignLookupSnapshots(DataRow targetRow, String sourceAlias, DataRow lookupRow) {
        Objects.requireNonNull(targetRow, "targetRow");
        if (blank(sourceAlias)) {
            throw new IllegalArgumentException("A snapshot source alias is required.");
        }
        var values = new LinkedHashMap<String, Object>();
        for (var field : fields) {
            if (blank(field.snapshotOf())) {
                continue;
            }
            var source = field.getSnapshotSource();
            if (!sourceAlias.equalsIgnoreCase(source.alias())) {
                continue;
            }
            var col = targetRow.table().findColumn(field.name());
            if (col == null || col.readOnly()) {
                throw new IllegalStateException("Missing or read-only snapshot target: " + field.name());
            }
            if (lookupRow != null && !lookupRow.table().containsColumn(source.column())) {
                throw new IllegalStateException("Missing snapshot source: " + source.column());
            }
            values.put(col.name(), lookupRow == null ? null : lookupRow.get(source.column()));
        }
        values.forEach(targetRow::set);
    }

    //  ● Relationships
    /** Adds a join using the table name as its alias. */
    public TableDef addJoin(String ownKeyField, String foreignTable) {
        return addJoin(ownKeyField, foreignTable, "");
    }
    /** Adds a join to the default Id column. */
    public TableDef addJoin(String ownKeyField, String foreignTable, String foreignAlias) {
        return addJoin(ownKeyField, foreignTable, foreignAlias, "Id");
    }
    /** Adds a join to a specified foreign key column. */
    public TableDef addJoin(String ownKeyField, String foreignTable, String foreignAlias, String foreignPrimaryKey) {
        var join = new TableDef();
        join.moduleDef = moduleDef;
        join.setName(foreignTable);
        join.owner = this;
        join.setAlias(foreignAlias);
        join.setKeyField(foreignPrimaryKey);
        join.setMasterField(ownKeyField);
        joins.add(join);
        return join;
    }
    /** Adds a detail table and links it to this master. */
    public TableDef addDetail(String detailTableName, String masterField, String detailField) {
        var detail = new TableDef();
        detail.moduleDef = moduleDef;
        detail.setName(detailTableName);
        detail.master = this;
        detail.setMasterField(masterField);
        detail.setDetailField(detailField);
        details.add(detail);
        return detail;
    }

    //  ● Fields
    /** Adds a field to this table. Defaults maxLength to -1. */
    public FieldDef addField(String name, DataFieldType type) {
        return addField(name, type, -1);
    }
    /** Adds a field to this table. Defaults flags to none. */
    public FieldDef addField(String name, DataFieldType type, int maxLength) {
        return addField(name, type, maxLength, EnumSet.noneOf(FieldFlags.class));
    }
    /** Adds a field to this table. Defaults group to General. */
    public FieldDef addField(String name, DataFieldType type, int maxLength, EnumSet<FieldFlags> flags) {
        return addField(name, type, maxLength, flags, null);
    }
    /** Adds a field to this table. Defaults titleKey to the implicit title. */
    public FieldDef addField(String name, DataFieldType type, int maxLength, EnumSet<FieldFlags> flags, String group) {
        return addField(name, type, maxLength, flags, group, null);
    }
    /** Adds a field to this table. Defaults alias to null. */
    public FieldDef addField(String name, DataFieldType type, int maxLength, EnumSet<FieldFlags> flags, String group,
                             String titleKey) {
        return addField(name, type, maxLength, flags, group, titleKey, null);
    }
    /** Adds a field to this table. Defaults decimals to -1. */
    public FieldDef addField(String name, DataFieldType type, int maxLength, EnumSet<FieldFlags> flags, String group,
                             String titleKey, String alias) {
        return addField(name, type, maxLength, flags, group, titleKey, alias, -1);
    }
    /** Adds a field to this table. Defaults lookupSource to null. */
    public FieldDef addField(String name, DataFieldType type, int maxLength, EnumSet<FieldFlags> flags, String group,
                             String titleKey, String alias, int decimals) {
        return addField(name, type, maxLength, flags, group, titleKey, alias, decimals, null);
    }
    /** Adds a field to this table. Defaults locator to null. */
    public FieldDef addField(String name, DataFieldType type, int maxLength, EnumSet<FieldFlags> flags, String group,
                             String titleKey, String alias, int decimals,
                             String lookupSource) {
        return addField(name, type, maxLength, flags, group, titleKey, alias, decimals, lookupSource, null);
    }
    /** Adds a field to this table. */
    public FieldDef addField(String name, DataFieldType type, int maxLength, EnumSet<FieldFlags> flags, String group,
                             String titleKey, String alias, int decimals,
                             String lookupSource, String locator) {
        var field = new FieldDef();
        field.setName(name);
        field.setDataType(type).setMaxLength(maxLength).setFlags(flags).setGroup(group);
        field.setTitleKey(titleKey);
        field.setAlias(alias).setDecimals(decimals).setLookupSource(lookupSource).setLocator(locator);
        field.setTableDef(this);
        fields.add(field);
        return field;
    }

    //  ● Primary keys
    /** Adds a key using the configured primary key type. Defaults name to the current key name. */
    public FieldDef addId() {
        return addId(null);
    }
    /** Adds a key using the configured primary key type. Defaults flags to Required and Hidden. */
    public FieldDef addId(String name) {
        return addId(name, keyFlags());
    }
    /** Adds a key using the configured primary key type. */
    public FieldDef addId(String name, EnumSet<FieldFlags> flags) {
        return addId(name, DbConfig.defaultPrimaryKeyType(), flags);
    }
    /** Adds a string or integer key with UI protection. Defaults flags to Required and Hidden. */
    public FieldDef addId(String name, DataFieldType type) {
        return addId(name, type, keyFlags());
    }
    /** Adds a string or integer key with UI protection. Defaults maxLength to 40. */
    public FieldDef addId(String name, DataFieldType type, EnumSet<FieldFlags> flags) {
        return addId(name, type, flags, 40);
    }
    /** Adds a string or integer key with UI protection. */
    public FieldDef addId(String name, DataFieldType type, EnumSet<FieldFlags> flags, int maxLength) {
        if (!keyType(type)) {
            throw new IllegalArgumentException("The key field must be a string or integer.");
        }
        var options = flags.clone();
        options.add(FieldFlags.ReadOnlyUI);
        var field = addField(name == null ? keyField : name, type, type == DataFieldType.String ? maxLength : -1, options);
        setKeyField(field.name());
        return field;
    }
    /** Adds a String primary key. Defaults name to the current key name. */
    public FieldDef addStringId() {
        return addStringId(null);
    }
    /** Adds a String primary key. Defaults flags to Required and Hidden. */
    public FieldDef addStringId(String name) {
        return addStringId(name, keyFlags());
    }
    /** Adds a String primary key. Defaults maxLength to 40. */
    public FieldDef addStringId(String name, EnumSet<FieldFlags> flags) {
        return addStringId(name, flags, 40);
    }
    /** Adds a String primary key. */
    public FieldDef addStringId(String name, EnumSet<FieldFlags> flags, int maxLength) {
        return addId(name, DataFieldType.String, flags, maxLength);
    }
    /** Adds a Integer primary key. Defaults name to the current key name. */
    public FieldDef addIntegerId() {
        return addIntegerId(null);
    }
    /** Adds a Integer primary key. Defaults flags to Required and Hidden. */
    public FieldDef addIntegerId(String name) {
        return addIntegerId(name, keyFlags());
    }
    /** Adds a Integer primary key. */
    public FieldDef addIntegerId(String name, EnumSet<FieldFlags> flags) {
        return addId(name, DataFieldType.Integer, flags);
    }
    /** Adds a Int64 primary key. Defaults name to the current key name. */
    public FieldDef addInt64Id() {
        return addInt64Id(null);
    }
    /** Adds a Int64 primary key. Defaults flags to Required and Hidden. */
    public FieldDef addInt64Id(String name) {
        return addInt64Id(name, keyFlags());
    }
    /** Adds a Int64 primary key. */
    public FieldDef addInt64Id(String name, EnumSet<FieldFlags> flags) {
        return addId(name, DataFieldType.Int64, flags);
    }

    //  ● Typed fields
    /** Adds a String field. Defaults maxLength to 96. */
    public FieldDef addString(String name) {
        return addString(name, 96);
    }
    /** Adds a String field. Defaults group to General. */
    public FieldDef addString(String name, int maxLength) {
        return addString(name, maxLength, null);
    }
    /** Adds a String field. Defaults titleKey to the implicit title. */
    public FieldDef addString(String name, int maxLength, String group) {
        return addString(name, maxLength, group, null);
    }
    /** Adds a String field. Defaults flags to none. */
    public FieldDef addString(String name, int maxLength, String group, String titleKey) {
        return addString(name, maxLength, group, titleKey, EnumSet.noneOf(FieldFlags.class));
    }
    /** Adds a String field. */
    public FieldDef addString(String name, int maxLength, String group, String titleKey, EnumSet<FieldFlags> flags) {
        return addField(name, DataFieldType.String, maxLength, flags, group, titleKey);
    }
    /** Adds a Integer field. Defaults group to General. */
    public FieldDef addInteger(String name) {
        return addInteger(name, null);
    }
    /** Adds a Integer field. Defaults titleKey to the implicit title. */
    public FieldDef addInteger(String name, String group) {
        return addInteger(name, group, null);
    }
    /** Adds a Integer field. Defaults flags to none. */
    public FieldDef addInteger(String name, String group, String titleKey) {
        return addInteger(name, group, titleKey, EnumSet.noneOf(FieldFlags.class));
    }
    /** Adds a Integer field. */
    public FieldDef addInteger(String name, String group, String titleKey, EnumSet<FieldFlags> flags) {
        return addField(name, DataFieldType.Integer, -1, flags, group, titleKey);
    }
    /** Adds a Int64 field. Defaults group to General. */
    public FieldDef addInt64(String name) {
        return addInt64(name, null);
    }
    /** Adds a Int64 field. Defaults titleKey to the implicit title. */
    public FieldDef addInt64(String name, String group) {
        return addInt64(name, group, null);
    }
    /** Adds a Int64 field. Defaults flags to none. */
    public FieldDef addInt64(String name, String group, String titleKey) {
        return addInt64(name, group, titleKey, EnumSet.noneOf(FieldFlags.class));
    }
    /** Adds a Int64 field. */
    public FieldDef addInt64(String name, String group, String titleKey, EnumSet<FieldFlags> flags) {
        return addField(name, DataFieldType.Int64, -1, flags, group, titleKey);
    }
    /** Adds a Double field. Defaults group to General. */
    public FieldDef addDouble(String name) {
        return addDouble(name, null);
    }
    /** Adds a Double field. Defaults decimals to -1. */
    public FieldDef addDouble(String name, String group) {
        return addDouble(name, group, -1);
    }
    /** Adds a Double field. Defaults titleKey to the implicit title. */
    public FieldDef addDouble(String name, String group, int decimals) {
        return addDouble(name, group, decimals, null);
    }
    /** Adds a Double field. Defaults flags to none. */
    public FieldDef addDouble(String name, String group, int decimals, String titleKey) {
        return addDouble(name, group, decimals, titleKey, EnumSet.noneOf(FieldFlags.class));
    }
    /** Adds a Double field. */
    public FieldDef addDouble(String name, String group, int decimals, String titleKey, EnumSet<FieldFlags> flags) {
        return addField(name, DataFieldType.Double, -1, flags, group, titleKey, null, decimals);
    }
    /** Adds a Decimal field. Defaults group to General. */
    public FieldDef addDecimal(String name) {
        return addDecimal(name, null);
    }
    /** Adds a Decimal field. Defaults decimals to -1. */
    public FieldDef addDecimal(String name, String group) {
        return addDecimal(name, group, -1);
    }
    /** Adds a Decimal field. Defaults titleKey to the implicit title. */
    public FieldDef addDecimal(String name, String group, int decimals) {
        return addDecimal(name, group, decimals, null);
    }
    /** Adds a Decimal field. Defaults flags to none. */
    public FieldDef addDecimal(String name, String group, int decimals, String titleKey) {
        return addDecimal(name, group, decimals, titleKey, EnumSet.noneOf(FieldFlags.class));
    }
    /** Adds a Decimal field. */
    public FieldDef addDecimal(String name, String group, int decimals, String titleKey, EnumSet<FieldFlags> flags) {
        return addField(name, DataFieldType.Decimal, -1, flags, group, titleKey, null, decimals);
    }
    /** Adds a Date field. Defaults group to General. */
    public FieldDef addDate(String name) {
        return addDate(name, null);
    }
    /** Adds a Date field. Defaults titleKey to the implicit title. */
    public FieldDef addDate(String name, String group) {
        return addDate(name, group, null);
    }
    /** Adds a Date field. Defaults flags to none. */
    public FieldDef addDate(String name, String group, String titleKey) {
        return addDate(name, group, titleKey, EnumSet.noneOf(FieldFlags.class));
    }
    /** Adds a Date field. */
    public FieldDef addDate(String name, String group, String titleKey, EnumSet<FieldFlags> flags) {
        return addField(name, DataFieldType.Date, -1, flags, group, titleKey);
    }
    /** Adds a DateTime field. Defaults group to General. */
    public FieldDef addDateTime(String name) {
        return addDateTime(name, null);
    }
    /** Adds a DateTime field. Defaults titleKey to the implicit title. */
    public FieldDef addDateTime(String name, String group) {
        return addDateTime(name, group, null);
    }
    /** Adds a DateTime field. Defaults flags to none. */
    public FieldDef addDateTime(String name, String group, String titleKey) {
        return addDateTime(name, group, titleKey, EnumSet.noneOf(FieldFlags.class));
    }
    /** Adds a DateTime field. */
    public FieldDef addDateTime(String name, String group, String titleKey, EnumSet<FieldFlags> flags) {
        return addField(name, DataFieldType.DateTime, -1, flags, group, titleKey);
    }
    /** Adds a Boolean field. Defaults group to General. */
    public FieldDef addBoolean(String name) {
        return addBoolean(name, null);
    }
    /** Adds a Boolean field. Defaults titleKey to the implicit title. */
    public FieldDef addBoolean(String name, String group) {
        return addBoolean(name, group, null);
    }
    /** Adds a Boolean field. Defaults flags to none. */
    public FieldDef addBoolean(String name, String group, String titleKey) {
        return addBoolean(name, group, titleKey, EnumSet.noneOf(FieldFlags.class));
    }
    /** Adds a Boolean field. */
    public FieldDef addBoolean(String name, String group, String titleKey, EnumSet<FieldFlags> flags) {
        var options = flags.clone();
        options.add(FieldFlags.Boolean);
        return addField(name, DataFieldType.Boolean, -1, options, group, titleKey);
    }
    /** Adds a Blob field. Defaults group to General. */
    public FieldDef addBlob(String name) {
        return addBlob(name, null);
    }
    /** Adds a Blob field. Defaults titleKey to the implicit title. */
    public FieldDef addBlob(String name, String group) {
        return addBlob(name, group, null);
    }
    /** Adds a Blob field. Defaults flags to none. */
    public FieldDef addBlob(String name, String group, String titleKey) {
        return addBlob(name, group, titleKey, EnumSet.noneOf(FieldFlags.class));
    }
    /** Adds a Blob field. */
    public FieldDef addBlob(String name, String group, String titleKey, EnumSet<FieldFlags> flags) {
        return addField(name, DataFieldType.Blob, -1, flags, group, titleKey);
    }
    /** Adds a TextBlob field. Defaults group to General. */
    public FieldDef addTextBlob(String name) {
        return addTextBlob(name, null);
    }
    /** Adds a TextBlob field. Defaults titleKey to the implicit title. */
    public FieldDef addTextBlob(String name, String group) {
        return addTextBlob(name, group, null);
    }
    /** Adds a TextBlob field. Defaults flags to none. */
    public FieldDef addTextBlob(String name, String group, String titleKey) {
        return addTextBlob(name, group, titleKey, EnumSet.noneOf(FieldFlags.class));
    }
    /** Adds a TextBlob field. */
    public FieldDef addTextBlob(String name, String group, String titleKey, EnumSet<FieldFlags> flags) {
        var options = flags.clone();
        options.add(FieldFlags.Memo);
        return addField(name, DataFieldType.TextBlob, -1, options, group, titleKey);
    }

    //  ● Properties
    /** Returns the module containing this table, or null for a standalone definition. */
    @JsonIgnore
    public ModuleDef moduleDef() {
        return moduleDef;
    }
    /** Establishes the root of a module before rebuilding child links. */
    void linkRoot(ModuleDef module) {
        moduleDef = module;
        master = null;
        owner = null;
        updateReferences();
    }
    /** Returns the parent of this join or null. */
    @JsonIgnore
    public TableDef owner() {
        return owner;
    }
    /** Returns the master of this detail or null. */
    @JsonIgnore
    public TableDef master() {
        return master;
    }
    /** Returns whether this table is a join. */
    @JsonIgnore
    public boolean isJoin() {
        return owner != null;
    }
    /** Returns whether this table is a detail. */
    @JsonIgnore
    public boolean isDetail() {
        return master != null;
    }
    /** Returns whether this table has details. */
    @JsonIgnore
    public boolean hasDetails() {
        return !details.isEmpty();
    }
    /** Returns whether this table has joins. */
    @JsonIgnore
    public boolean hasJoins() {
        return !joins.isEmpty();
    }
    /** Returns the table alias. */
    public String alias() {
        return blank(alias) ? name() : alias;
    }
    /** Sets the table alias. */
    public void setAlias(String value) {
        if (!Objects.equals(alias, value)) {
            alias = value;
            notifyPropertyChanged("alias");
        }
    }
    /** Returns the primary key name. */
    public String keyField() {
        return keyField;
    }
    /** Sets the primary key name. */
    public void setKeyField(String value) {
        if (!Objects.equals(keyField, value)) {
            keyField = value;
            notifyPropertyChanged("keyField");
        }
    }
    /** Returns the parent field name. */
    public String masterField() {
        return masterField;
    }
    /** Sets the parent field name. */
    public void setMasterField(String value) {
        if (!Objects.equals(masterField, value)) {
            masterField = value;
            notifyPropertyChanged("masterField");
        }
    }
    /** Returns the detail relation field name. */
    public String detailField() {
        return Objects.requireNonNullElse(detailField, "");
    }
    /** Sets the detail relation field name. */
    public void setDetailField(String value) {
        if (!Objects.equals(detailField, value)) {
            detailField = value;
            notifyPropertyChanged("detailField");
        }
    }
    /** Returns the one-to-one relation flag. */
    @JsonProperty("IsOneToOne")
    public boolean isOneToOne() {
        return isOneToOne;
    }
    /** Sets the one-to-one relation flag. */
    @JsonProperty("IsOneToOne")
    public void setOneToOne(boolean value) {
        if (isOneToOne != value) {
            isOneToOne = value;
            notifyPropertyChanged("isOneToOne");
        }
    }
    /** Returns the UI visibility flag. */
    @JsonProperty("IsUiVisible")
    public boolean isUiVisible() {
        return isUiVisible;
    }
    /** Sets the UI visibility flag. */
    @JsonProperty("IsUiVisible")
    public void setUiVisible(boolean value) {
        if (isUiVisible != value) {
            isUiVisible = value;
            notifyPropertyChanged("isUiVisible");
        }
    }
    /** Returns the mutable list of fields. */
    @JsonProperty
    public DefList<FieldDef> fields() {
        return fields;
    }
    /** Returns the mutable list of details. */
    @JsonProperty
    public DefList<TableDef> details() {
        return details;
    }
    /** Returns the mutable list of joins. */
    @JsonProperty
    public DefList<TableDef> joins() {
        return joins;
    }
    /** Returns the mutable list of field groups. */
    @JsonProperty
    public List<String> fieldGroups() {
        return fieldGroups;
    }
}
