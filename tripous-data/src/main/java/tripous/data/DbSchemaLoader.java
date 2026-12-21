/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/** Reads the physical database schema from the SQL resources packaged with tripous-data. */
public final class DbSchemaLoader {
    private static final String fields = "SchemaName TableName FieldName DataType DataSubType IsNullable "
            + "SizeInChars SizeInBytes DecimalPrecision DecimalScale DefaultValue Expression OrdinalPosition";

    /** Resource names in load order, with the column contract shared by all dialects. */
    private enum Query {
        Tables("SchemaName TableName"),
        TableFields(fields),
        Views("SchemaName TableName Definition"),
        ViewFields(fields),
        Indexes("SchemaName TableName IndexName FieldName FieldPosition IsUnique IndexType"),
        Constraints("SchemaName TableName ConstraintName ConstraintTypeText ConstraintType FieldName "
                + "ForeignTable ForeignField UpdateRule DeleteRule FieldPosition"),
        Triggers("SchemaName TableName TriggerName TriggerType Definition"),
        Procedures("SchemaName ProcedureName ProcedureType Definition"),
        Sequences("SchemaName SequenceName CurrentValue InitialValue IncrementBy");

        private final List<String> required;

        //  ● Construction
        /** Records the columns required even when the query returns no rows. */
        Query(String names) {
            required = List.of(names.split(" "));
        }
    }

    /** Catalog names can repeat in different schemas. */
    private record RelationKey(String schema, String name) {
    }
    /** Index names need only be unique within a table. */
    private record IndexKey(DbMetaTable table, String name) {
    }
    /** An internal constraint identifier distinguishes unnamed foreign keys. */
    private record ConstraintKey(DbMetaTable table, ConstraintType type, String id) {
    }

    private final DbSchema schema;
    private final Map<RelationKey, DbMetaTable> tables = new HashMap<>();
    private final Map<RelationKey, DbMetaView> views = new HashMap<>();
    private final Map<IndexKey, DbMetaIndex> indexes = new HashMap<>();
    private final Map<ConstraintKey, DbMetaConstraint> constraints = new HashMap<>();

    //  ● Resource loading
    /** Reads one UTF-8 resource relative to this class, including when running on the module path. */
    private static String resource(DbServerType serverType, Query query) {
        String folder = serverType == DbServerType.Firebird ? "FirebirdSql" : serverType.name();
        String path = "metadata/sql/" + folder + "/" + query.name() + ".sql";
        try (var stream = DbSchemaLoader.class.getResourceAsStream(path)) {
            if (stream == null) {
                throw new IllegalStateException("Metadata SQL resource not found: " + path);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new UncheckedIOException("Cannot read metadata SQL resource: " + path, ex);
        }
    }
    /** Rejects an incompatible result before consuming any rows. */
    private static void checkColumns(DataTable tbl, DbServerType serverType, Query query) {
        for (String name : query.required) {
            if (!tbl.containsColumn(name)) {
                throw new IllegalStateException("Metadata SQL resource " + serverType + "/" + query
                        + ".sql did not return the required column '" + name + "'.");
            }
        }
    }

    //  ● Row values
    /** Treats optional missing columns and SQL NULL as empty text. */
    private static String text(DataRow row, String name) {
        return row.table().containsColumn(name) ? Objects.toString(row.get(name), "") : "";
    }
    /** Reads integral catalog values and flags without silently truncating numeric results. */
    private static long number(DataRow row, String name) {
        Object value = row.table().containsColumn(name) ? row.get(name) : null;
        return switch (value) {
            case null -> 0;
            case Boolean flag -> flag ? 1 : 0;
            case Long n -> n;
            case Integer n -> n;
            case BigDecimal n -> n.longValueExact();
            default -> new BigDecimal(value.toString().strip()).longValueExact();
        };
    }
    /** Checks the range of column sizes, positions and constraint codes. */
    private static int integer(DataRow row, String name) {
        return Math.toIntExact(number(row, name));
    }
    /** Preserves the field order supplied by each metadata query. */
    private static String append(String previous, String field) {
        return previous.isEmpty() ? field : previous + ";" + field;
    }
    /** Maps the stable SQL code independently of enum declaration order. */
    private static ConstraintType constraintType(int code) {
        for (var type : ConstraintType.values()) {
            if (type.value() == code) {
                return type;
            }
        }
        return ConstraintType.Unknown;
    }
    /** Uses normalized names for lookup only. */
    private static RelationKey relationKey(DataRow row) {
        return new RelationKey(text(row, "SchemaName").toUpperCase(Locale.ROOT),
                text(row, "TableName").strip().toUpperCase(Locale.ROOT));
    }
    /** Copies the original spelling of a catalog object's name and owner. */
    private static <T extends DbMetaObject> T named(T item, DataRow row, String name) {
        item.setSchemaName(text(row, "SchemaName"));
        item.setName(name);
        return item;
    }

    //  ● Metadata assembly
    /** Finds the table or creates it when a related query supplies the first reference. */
    private DbMetaTable table(DataRow row) {
        return tables.computeIfAbsent(relationKey(row), key -> {
            var table = named(new DbMetaTable(), row, text(row, "TableName").strip());
            schema.tables().add(table);
            return table;
        });
    }
    /** Groups view definitions and fields by schema and view name. */
    private DbMetaView view(DataRow row) {
        return views.computeIfAbsent(relationKey(row), key -> {
            var view = named(new DbMetaView(), row, text(row, "TableName").strip());
            schema.views().add(view);
            return view;
        });
    }
    /** Maps a table or view field, preserving native type and expression text. */
    private static DbMetaColumn column(DataRow row) {
        var col = named(new DbMetaColumn(), row, text(row, "FieldName"));
        col.setDataType(text(row, "DataType"));
        col.setDataSubType(text(row, "DataSubType"));
        col.setIsNullable(number(row, "IsNullable") != 0);
        col.setSizeInChars(integer(row, "SizeInChars"));
        col.setSizeInBytes(integer(row, "SizeInBytes"));
        col.setPrecision(integer(row, "DecimalPrecision"));
        col.setScale(integer(row, "DecimalScale"));
        col.setDefaultValue(text(row, "DefaultValue"));
        col.setExpression(text(row, "Expression"));
        col.setOrdinalPosition(integer(row, "OrdinalPosition"));
        col.setIsIdentity(number(row, "IsIdentity") != 0);
        col.setIsComputed(number(row, "IsComputed") != 0);
        return col;
    }
    /** Combines index fields and preserves expressions that have no column name. */
    private void addIndexField(DataRow row) {
        var owner = table(row);
        String name = text(row, "IndexName");
        var key = new IndexKey(owner, name.toUpperCase(Locale.ROOT));
        var index = indexes.computeIfAbsent(key, ignored -> {
            var item = named(new DbMetaIndex(), row, name);
            item.setIsUnique(number(row, "IsUnique") != 0);
            item.setIndexType(text(row, "IndexType"));
            item.setSourceCode(text(row, "Definition"));
            owner.indexes().add(item);
            return item;
        });
        String field = text(row, "FieldName");
        if (!field.isEmpty()) {
            index.setColumns(append(index.columns(), field));
        }
        String expression = text(row, "FieldExpression");
        if (!expression.isEmpty()) {
            index.setSourceCode(index.sourceCode().isEmpty() ? expression : index.sourceCode() + ", " + expression);
        }
    }
    /** Keeps foreign keys separate from the table's other constraints. */
    private static DbMetaConstraint newConstraint(DataRow row, DbMetaTable owner, ConstraintType type) {
        DbMetaConstraint item;
        if (type == ConstraintType.ForeignKey) {
            var fk = new DbMetaForeignKey();
            fk.setForeignTable(text(row, "ForeignTable"));
            fk.setUpdateRule(text(row, "UpdateRule"));
            fk.setDeleteRule(text(row, "DeleteRule"));
            owner.foreignKeys().add(fk);
            item = fk;
        } else {
            item = new DbMetaConstraint();
            owner.constraints().add(item);
        }
        item.setConstraintType(type);
        item.setConstraintTypeText(text(row, "ConstraintTypeText"));
        item.setSourceCode(text(row, "Definition"));
        return named(item, row, text(row, "ConstraintName"));
    }
    /** Appends matching local and referenced fields in the same order. */
    private void addConstraintField(DataRow row) {
        var owner = table(row);
        var type = constraintType(integer(row, "ConstraintType"));
        String id = text(row, row.table().containsColumn("ConstraintId") ? "ConstraintId" : "ConstraintName");
        var key = new ConstraintKey(owner, type, id.toUpperCase(Locale.ROOT));
        var item = constraints.computeIfAbsent(key, ignored -> newConstraint(row, owner, type));
        item.setColumns(append(item.columns(), text(row, "FieldName")));
        if (item instanceof DbMetaForeignKey fk) {
            fk.setForeignFields(append(fk.foreignFields(), text(row, "ForeignField")));
        }
    }
    /** Ignores view triggers rather than creating a spurious table for a view. */
    private void addTrigger(DataRow row) {
        var key = relationKey(row);
        if (!tables.containsKey(key) && views.containsKey(key)) {
            return;
        }
        var trigger = named(new DbMetaTrigger(), row, text(row, "TriggerName"));
        trigger.setTableName(text(row, "TableName").strip());
        trigger.setTriggerType(text(row, "TriggerType"));
        trigger.setSourceCode(text(row, "Definition"));
        table(row).triggers().add(trigger);
    }
    /** Applies a single row to the snapshot under construction. */
    private void addRow(Query query, DataRow row) {
        switch (query) {
            case Tables -> table(row).setSourceCode(text(row, "Definition"));
            case TableFields -> table(row).columns().add(column(row));
            case Views -> view(row).setSourceCode(text(row, "Definition"));
            case ViewFields -> view(row).columns().add(column(row));
            case Indexes -> addIndexField(row);
            case Constraints -> addConstraintField(row);
            case Triggers -> addTrigger(row);
            case Procedures -> {
                var procedure = named(new DbMetaProcedure(), row, text(row, "ProcedureName"));
                procedure.setProcedureType(text(row, "ProcedureType"));
                procedure.setSourceCode(text(row, "Definition"));
                schema.procedures().add(procedure);
            }
            case Sequences -> {
                var sequence = named(new DbMetaSequence(), row, text(row, "SequenceName"));
                sequence.setCurrentValue(number(row, "CurrentValue"));
                sequence.setInitialValue(number(row, "InitialValue"));
                sequence.setIncrementBy(number(row, "IncrementBy"));
                schema.sequences().add(sequence);
            }
        }
    }

    //  ● Construction
    /** Keeps lookup maps local to one load. */
    private DbSchemaLoader(DbConnectionInfo connectionInfo) {
        schema = new DbSchema(connectionInfo);
    }

    //  ● Loading
    /** Reads a fresh, unregistered snapshot in a single transaction using the selected dialect. */
    public static DbSchema load(DbConnectionInfo connectionInfo) throws SQLException {
        var loader = new DbSchemaLoader(connectionInfo);
        var store = new SqlStore(connectionInfo);
        var serverType = connectionInfo.dbServerType();
        try (var context = store.beginTransactionContext()) {
            for (var query : Query.values()) {
                String sql = resource(serverType, query);
                if (sql.isBlank()) {
                    continue;
                }
                try (var tbl = store.select(context, sql)) {
                    checkColumns(tbl, serverType, query);
                    for (var row : tbl.rows()) {
                        loader.addRow(query, row);
                    }
                }
            }
            context.commit();
        }
        loader.schema.markLoaded();
        return loader.schema;
    }
}
