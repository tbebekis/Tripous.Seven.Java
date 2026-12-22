/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.AppUser;
import tripous.BaseDef;
import tripous.DefList;
import tripous.JsonIgnore;
import tripous.JsonProperty;
import tripous.TypeStore;
import tripous.UserContext;
import tripous.UserLevel;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.StringJoiner;
import java.util.TreeMap;

/** Describes an item tree, its list and stock queries, and the policies of a data module. */
public class ModuleDef extends BaseDef {
    static {
        TypeStore.register(DataModule.class);
    }

    private TableDef table = new TableDef();
    private SelectDefs selectList = new SelectDefs();
    private SelectDefs stocks = new SelectDefs();
    private DefList<ItemFactBoxDef> factBoxes = new DefList<>(ItemFactBoxDef.class);
    private EnumSet<UserLevel> securityLevel = EnumSet.noneOf(UserLevel.class);
    private final Map<String, List<String>> detailOrder = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    private String connectionName;
    private String className;
    private String group;
    private String description;
    private String itemCaptionField;
    private String rowVersionFieldName;
    private boolean requireRowVersionOnDelete;
    private String codeProvider;
    private String codeFieldName;
    private boolean isSingleSelect;
    private boolean useFilters = true;
    private boolean cascadeDeletes = true;

    //  ● Private methods
    /** Tests an optional descriptor setting. */
    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
    /** Validates the shared requirements of generated codes and row versions. */
    private FieldDef checkGeneratedField(String name, String role) {
        var field = table.findField(name);
        if (field == null || field.dataType() != DataFieldType.String || !field.isNativeField()
                || field.isNoInsertOrUpdate() || name.equalsIgnoreCase(table.keyField())) {
            throw new IllegalStateException(role + " field '" + name
                    + "' must be a writable native string field other than the top table's primary key.");
        }
        return field;
    }
    /** Collects item tables in preorder, omitting joins. */
    private static void collectTables(TableDef item, List<TableDef> result) {
        result.add(item);
        for (var detail : item.details()) {
            collectTables(detail, result);
        }
    }

    //  ● Construction
    /** Creates a module with an empty top table and no access requirements. */
    public ModuleDef() {
    }

    //  ● Module creation
    /** Creates an independent module without a user context. */
    public DataModule create() throws SQLException {
        return create(null);
    }
    /** Checks access before constructing the configured module and initializing its session. */
    public DataModule create(UserContext context) throws SQLException {
        checkAccess(context);
        var module = TypeStore.createInstance(className(), DataModule.class);
        try {
            module.initialize(this, context);
            return module;
        } catch (SQLException | RuntimeException | Error ex) {
            try {
                module.close();
            } catch (RuntimeException cleanup) {
                ex.addSuppressed(cleanup);
            }
            throw ex;
        }
    }

    //  ● Descriptor operations
    /** Checks the item tree, SELECT definitions and optional generated fields. */
    @Override
    public void checkDescriptor() {
        super.checkDescriptor();
        if (table == null) {
            throw new IllegalStateException("The data module requires a top table definition.");
        }
        table.checkDescriptor();
        selectList.checkDescriptors();
        stocks.checkDescriptors();
        factBoxes.checkDescriptors();
        if (requireRowVersionOnDelete && blank(rowVersionFieldName)) {
            throw new IllegalStateException("RequireRowVersionOnDelete requires RowVersionFieldName.");
        }
        if (!blank(rowVersionFieldName)) {
            var field = checkGeneratedField(rowVersionFieldName, "Row version");
            if (field.maxLength() != -1 && field.maxLength() < 36) {
                throw new IllegalStateException("Row version field '" + field.name() + "' must hold a 36-character UUID.");
            }
            if (!blank(codeProvider) && field.name().equalsIgnoreCase(codeFieldName())) {
                throw new IllegalStateException("The automatic code and row version require different fields.");
            }
        }
        if (!blank(codeProvider)) {
            checkGeneratedField(codeFieldName(), "Code");
            DataRegistry.codeProviders().get(codeProvider).checkDescriptor();
        }
    }
    /** Restores runtime links after loading or editing the descriptor collections. */
    @Override
    public void updateReferences() {
        if (table != null) {
            table.linkRoot(this);
        }
        selectList.forEach(select -> select.setOwner(this));
        stocks.forEach(stock -> stock.setOwner(this));
    }
    /** Restores references and returns the top table followed by its details in tree order. */
    public List<TableDef> getTables() {
        updateReferences();
        var result = new ArrayList<TableDef>();
        if (table != null) {
            collectTables(table, result);
        }
        return result;
    }
    /** Copies the module and reconnects all references inside the copy. */
    @Override
    public ModuleDef clone() {
        return (ModuleDef) super.clone();
    }

    //  ● Access
    /** Checks all required flags after applying the Admin, User and Guest hierarchy. */
    public boolean canAccess(AppUser user) {
        var levels = user == null ? EnumSet.noneOf(UserLevel.class) : user.userLevel();
        if (levels.contains(UserLevel.God)) {
            return true;
        }
        if (levels.contains(UserLevel.Admin)) {
            levels.add(UserLevel.User);
        }
        if (levels.contains(UserLevel.User)) {
            levels.add(UserLevel.Guest);
        }
        return levels.containsAll(securityLevel);
    }
    /** Rejects a context that lacks any required level. */
    void checkAccess(UserContext context) {
        if (!canAccess(context == null ? null : context.currentUser())) {
            throw new SecurityException("Access denied to data module '" + name() + "'.");
        }
    }
    /** Returns a copy of the required levels. */
    @JsonIgnore
    public EnumSet<UserLevel> securityLevel() {
        return securityLevel.clone();
    }
    /** Requires a single level, or none for unrestricted access. */
    public ModuleDef setSecurityLevel(UserLevel value) {
        return setSecurityLevel(EnumSet.of(value));
    }
    /** Requires all supplied flags and treats None as zero. */
    public ModuleDef setSecurityLevel(EnumSet<UserLevel> value) {
        var next = value.clone();
        next.remove(UserLevel.None);
        if (!securityLevel.equals(next)) {
            securityLevel = next;
            notifyPropertyChanged("securityLevel");
        }
        return this;
    }

    //  ● Properties
    /** Uses the configured default key type until the top key has been declared. */
    @JsonIgnore
    public boolean guidOids() {
        var key = table == null ? null : table.findField(table.keyField());
        return (key == null ? DbConfig.defaultPrimaryKeyType() : key.dataType()) == DataFieldType.String;
    }
    /** Returns the top item table. */
    public TableDef table() {
        return table;
    }
    /** Sets the top item table. */
    public ModuleDef setTable(TableDef value) {
        if (table != value) {
            table = value;
            notifyPropertyChanged("table");
        }
        return this;
    }
    /** Returns the list SELECT definitions. */
    public SelectDefs selectList() {
        return selectList;
    }
    /** Sets the list SELECT definitions. */
    public ModuleDef setSelectList(SelectDefs value) {
        if (selectList != value) {
            selectList = value == null ? new SelectDefs() : value;
            notifyPropertyChanged("selectList");
        }
        return this;
    }
    /** Returns the independent stock SELECT definitions. */
    public SelectDefs stocks() {
        return stocks;
    }
    /** Sets the independent stock SELECT definitions. */
    public ModuleDef setStocks(SelectDefs value) {
        if (stocks != value) {
            stocks = value == null ? new SelectDefs() : value;
            notifyPropertyChanged("stocks");
        }
        return this;
    }
    /** Returns the item FactBoxes in presentation order. */
    public DefList<ItemFactBoxDef> factBoxes() {
        return factBoxes;
    }
    /** Replaces the item FactBoxes, treating null as an empty collection. */
    public ModuleDef setFactBoxes(DefList<ItemFactBoxDef> value) {
        if (factBoxes != value) {
            factBoxes = value == null ? new DefList<>(ItemFactBoxDef.class) : value;
            notifyPropertyChanged("factBoxes");
        }
        return this;
    }
    /** Returns the connection name. */
    public String connectionName() {
        return blank(connectionName) ? DbConfig.defaultConnectionName() : connectionName;
    }
    /** Sets the connection name. */
    public ModuleDef setConnectionName(String value) {
        if (!Objects.equals(connectionName, value)) {
            connectionName = value;
            notifyPropertyChanged("connectionName");
        }
        return this;
    }
    /** Returns the runtime module class name. */
    public String className() {
        return blank(className) ? DataModule.class.getName() : className;
    }
    /** Sets the runtime module class name. */
    public ModuleDef setClassName(String value) {
        if (!Objects.equals(className, value)) {
            className = value;
            notifyPropertyChanged("className");
        }
        return this;
    }
    /** Returns the module group. */
    public String group() {
        return blank(group) ? "General" : group;
    }
    /** Sets the module group. */
    public ModuleDef setGroup(String value) {
        if (!Objects.equals(group, value)) {
            group = value;
            notifyPropertyChanged("group");
        }
        return this;
    }
    /** Returns the module description. */
    public String description() {
        return description;
    }
    /** Sets the module description. */
    public ModuleDef setDescription(String value) {
        if (!Objects.equals(description, value)) {
            description = value;
            notifyPropertyChanged("description");
        }
        return this;
    }
    /** Returns the single SELECT option. */
    @JsonProperty("IsSingleSelect")
    public boolean isSingleSelect() {
        return isSingleSelect;
    }
    /** Sets the single SELECT option. */
    @JsonProperty("IsSingleSelect")
    public ModuleDef setSingleSelect(boolean value) {
        if (isSingleSelect != value) {
            isSingleSelect = value;
            notifyPropertyChanged("isSingleSelect");
        }
        return this;
    }
    /** Returns the list filtering option. */
    public boolean useFilters() {
        return useFilters;
    }
    /** Sets the list filtering option. */
    public ModuleDef setUseFilters(boolean value) {
        if (useFilters != value) {
            useFilters = value;
            notifyPropertyChanged("useFilters");
        }
        return this;
    }
    /** Returns the cascade delete option. */
    public boolean cascadeDeletes() {
        return cascadeDeletes;
    }
    /** Sets the cascade delete option. */
    public ModuleDef setCascadeDeletes(boolean value) {
        if (cascadeDeletes != value) {
            cascadeDeletes = value;
            notifyPropertyChanged("cascadeDeletes");
        }
        return this;
    }
    /** Returns the item caption field. */
    public String itemCaptionField() {
        if (!blank(itemCaptionField) || table == null) {
            return itemCaptionField;
        }
        for (String name : List.of("Name", "Code", "Description", "Id")) {
            var field = table.findField(name);
            if (field != null) {
                return field.name();
            }
        }
        return table.fields().stream().filter(field -> field.dataType() == DataFieldType.String)
                .map(FieldDef::name).findFirst().orElse(null);
    }
    /** Sets the item caption field. */
    public ModuleDef setItemCaptionField(String value) {
        if (!Objects.equals(itemCaptionField, value)) {
            itemCaptionField = value;
            notifyPropertyChanged("itemCaptionField");
        }
        return this;
    }
    /** Returns the optional row version field name. */
    public String rowVersionFieldName() {
        return rowVersionFieldName;
    }
    /** Sets the optional row version field name. */
    public ModuleDef setRowVersionFieldName(String value) {
        if (!Objects.equals(rowVersionFieldName, value)) {
            rowVersionFieldName = value;
            notifyPropertyChanged("rowVersionFieldName");
        }
        return this;
    }
    /** Returns whether the caller must supply the version seen before deletion. */
    public boolean requireRowVersionOnDelete() {
        return requireRowVersionOnDelete;
    }
    /** Requires an expected version on every module deletion when enabled. */
    public ModuleDef setRequireRowVersionOnDelete(boolean value) {
        if (requireRowVersionOnDelete != value) {
            requireRowVersionOnDelete = value;
            notifyPropertyChanged("requireRowVersionOnDelete");
        }
        return this;
    }
    /** Returns the registered code provider name. */
    public String codeProvider() {
        return codeProvider;
    }
    /** Sets the registered code provider name. */
    public ModuleDef setCodeProvider(String value) {
        if (!Objects.equals(codeProvider, value)) {
            codeProvider = value;
            notifyPropertyChanged("codeProvider");
            notifyPropertyChanged("codeFieldName");
        }
        return this;
    }
    /** Returns the automatic code field name. */
    public String codeFieldName() {
        return blank(codeFieldName) && !blank(codeProvider) ? "Code" : codeFieldName;
    }
    /** Sets the automatic code field name. */
    public ModuleDef setCodeFieldName(String value) {
        if (!Objects.equals(codeFieldName, value)) {
            codeFieldName = value;
            notifyPropertyChanged("codeFieldName");
        }
        return this;
    }
    /** Returns the live display order of direct details keyed by parent table name. */
    public Map<String, List<String>> detailOrder() {
        return detailOrder;
    }
    /** Copies display orders while retaining case-insensitive parent lookup. */
    public ModuleDef setDetailOrder(Map<String, List<String>> value) {
        if (value != detailOrder) {
            detailOrder.clear();
            if (value != null) {
                value.forEach((name, order) -> detailOrder.put(name, new ArrayList<>(order)));
            }
            notifyPropertyChanged("detailOrder");
        }
        return this;
    }

    //  ● JSON
    /** Writes C# flag names in ascending bit order. */
    @JsonProperty("SecurityLevel")
    public String jsonSecurityLevel() {
        var names = new StringJoiner(", ").setEmptyValue("None");
        securityLevel.forEach(level -> names.add(level.name()));
        return names.toString();
    }
    /** Rejects unknown flags before replacing the access requirements. */
    public void setJsonSecurityLevel(String value) {
        var levels = EnumSet.noneOf(UserLevel.class);
        if (value != null) {
            for (String part : value.split(",", -1)) {
                String name = part.strip();
                levels.add(EnumSet.allOf(UserLevel.class).stream().filter(level -> level.name().equalsIgnoreCase(name))
                        .findFirst().orElseThrow(() -> new IllegalArgumentException("Unknown user level: " + name)));
            }
        }
        setSecurityLevel(levels);
    }
}
