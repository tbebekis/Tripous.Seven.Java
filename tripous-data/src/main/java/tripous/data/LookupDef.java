/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.BaseDef;
import tripous.IDef;
import tripous.TypeStore;

import java.lang.reflect.Modifier;
import java.util.Objects;

/** Describes a choice list. Each call to create returns an independent source. */
public class LookupDef extends BaseDef {
    static {
        TypeStore.register(LookupSource.class);
    }

    private boolean useNullItem;
    private String valueField = "Id";
    private String displayField = "Name";
    private String connectionName;
    private String sqlText;
    private String tableName;
    private String enumTypeName;
    private String className;
    private String form;

    //  ● Construction
    /** Creates a lookup using Id and Name as its value and display fields. */
    public LookupDef() {
    }
    /** Validates and initializes a registered source without loading its items. */
    public LookupSource create() {
        checkDescriptor();
        var result = TypeStore.createInstance(className(), LookupSource.class);
        result.initialize(this);
        return result;
    }

    //  ● Descriptor operations
    /** Checks field names and registered types without constructing a source. */
    @Override
    public void checkDescriptor() {
        super.checkDescriptor();
        if (valueField == null || valueField.isBlank() || displayField == null || displayField.isBlank()) {
            throw new IllegalStateException("Lookup '" + name() + "' requires value and display field names.");
        }
        if (enumTypeName != null && !enumTypeName.isBlank()) {
            var type = TypeStore.find(enumTypeName);
            if (type == null || !type.isEnum()) {
                throw new IllegalStateException("Lookup '" + name() + "' has an invalid enum type '" + enumTypeName + "'.");
            }
        }
        var type = TypeStore.find(className());
        if (type == null || !LookupSource.class.isAssignableFrom(type) || Modifier.isAbstract(type.getModifiers())
                || !Modifier.isPublic(type.getModifiers()) || type.getTypeParameters().length != 0) {
            throw new IllegalStateException("Lookup '" + name() + "' has an invalid source type '" + className() + "'.");
        }
        try {
            type.getConstructor();
        } catch (NoSuchMethodException ex) {
            throw new IllegalStateException("Lookup source '" + className() + "' needs a public no-argument constructor.", ex);
        }
    }
    /** Retains dynamic defaults when copying a descriptor or restoring its initial values. */
    @Override
    public void assign(IDef source) {
        super.assign(source);
        if (source instanceof LookupDef other) {
            setConnectionName(other.connectionName);
            setClassName(other.className);
            setForm(other.form);
        }
    }

    //  ● Properties
    /** Returns whether to prepend an empty choice. */
    public boolean useNullItem() {
        return useNullItem;
    }
    /** Sets whether to prepend an empty choice. */
    public LookupDef setUseNullItem(boolean value) {
        if (useNullItem != value) {
            useNullItem = value;
            notifyPropertyChanged("useNullItem");
        }
        return this;
    }
    /** Returns the column holding the stored value. */
    public String valueField() {
        return valueField;
    }
    /** Sets the column holding the stored value. */
    public LookupDef setValueField(String value) {
        if (!Objects.equals(valueField, value)) {
            valueField = value;
            notifyPropertyChanged("valueField");
        }
        return this;
    }
    /** Returns the column holding the display text. */
    public String displayField() {
        return displayField;
    }
    /** Sets the column holding the display text. */
    public LookupDef setDisplayField(String value) {
        if (!Objects.equals(displayField, value)) {
            displayField = value;
            notifyPropertyChanged("displayField");
        }
        return this;
    }
    /** Returns the database connection name. */
    public String connectionName() {
        return connectionName == null || connectionName.isBlank() ? DbConfig.defaultConnectionName() : connectionName;
    }
    /** Sets the database connection name. */
    public LookupDef setConnectionName(String value) {
        if (!Objects.equals(connectionName, value)) {
            connectionName = value;
            notifyPropertyChanged("connectionName");
        }
        return this;
    }
    /** Returns the query used when no table is specified. */
    public String sqlText() {
        return sqlText;
    }
    /** Sets the query used when no table is specified. */
    public LookupDef setSqlText(String value) {
        if (!Objects.equals(sqlText, value)) {
            sqlText = value;
            notifyPropertyChanged("sqlText");
        }
        return this;
    }
    /** Returns the source table name. */
    public String tableName() {
        return tableName;
    }
    /** Sets the source table name. */
    public LookupDef setTableName(String value) {
        if (!Objects.equals(tableName, value)) {
            tableName = value;
            notifyPropertyChanged("tableName");
        }
        return this;
    }
    /** Returns the registered enum type name. */
    public String enumTypeName() {
        return enumTypeName;
    }
    /** Sets the registered enum type name. */
    public LookupDef setEnumTypeName(String value) {
        if (!Objects.equals(enumTypeName, value)) {
            enumTypeName = value;
            notifyPropertyChanged("enumTypeName");
        }
        return this;
    }
    /** Returns the registered lookup source type name. */
    public String className() {
        return className == null || className.isBlank() ? LookupSource.class.getName() : className;
    }
    /** Sets the registered lookup source type name. */
    public LookupDef setClassName(String value) {
        if (!Objects.equals(className, value)) {
            className = value;
            notifyPropertyChanged("className");
        }
        return this;
    }
    /** Returns the related form name. */
    public String form() {
        return form == null || form.isBlank() ? name() : form;
    }
    /** Sets the related form name. */
    public LookupDef setForm(String value) {
        if (!Objects.equals(form, value)) {
            form = value;
            notifyPropertyChanged("form");
        }
        return this;
    }
}
