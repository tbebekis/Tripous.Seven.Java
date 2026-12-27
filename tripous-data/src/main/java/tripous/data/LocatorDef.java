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
import tripous.IDef;
import tripous.JsonIgnore;
import tripous.JsonProperty;
import tripous.TypeStore;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.StringJoiner;

/** Describes a search source, its available fields and the results presented for selection. */
public class LocatorDef extends BaseDef {
    static {
        TypeStore.register(Locator.class);
    }

    private String className;
    private String source;
    private String keyField;
    private String form;
    private String webForm;
    private String orderBy;
    private int minimumSearchLength;
    private int maximumResultCount;
    private EnumSet<LocatorActions> allowedActions = LocatorActions.all();
    private final DefList<LocatorParameterDef> parameters = new DefList<>(LocatorParameterDef.class);
    private final DefList<LocatorFieldDef> fields = new DefList<>(LocatorFieldDef.class);
    private final List<String> singleRowSearchFields = new ArrayList<>();
    private final List<String> multiRowSearchFields = new ArrayList<>();
    private final List<String> resultFields = new ArrayList<>();
    private final List<String> listVisibleFields = new ArrayList<>();

    //  ● Private methods
    /** Preserves the first spelling and insertion order of nonblank names. */
    private static void addNames(List<String> target, String... names) {
        for (String name : names) {
            if (name != null && !name.isBlank() && target.stream().noneMatch(name::equalsIgnoreCase)) {
                target.add(name);
            }
        }
    }
    /** Requires every name in the supplied selection to refer to a declared field. */
    private void checkFields(List<String> names, String property) {
        for (String name : names) {
            if (!fields.containsName(name)) {
                throw new IllegalStateException("Locator '" + name() + "' has an unknown " + property + " field: " + name);
            }
        }
    }

    //  ● Construction
    /** Creates a locator with all reference actions enabled. */
    public LocatorDef() {
    }

    //  ● Descriptor operations
    /** Validates the effective search and display fields without executing the source. */
    @Override
    public void checkDescriptor() {
        super.checkDescriptor();
        if (source() == null || source().isBlank() || keyField() == null || keyField().isBlank()) {
            throw new IllegalStateException("Locator '" + name() + "' requires a source and key field.");
        }
        if (fields.isEmpty() || resultFields.isEmpty()) {
            throw new IllegalStateException("Locator '" + name() + "' requires fields and result fields.");
        }
        parameters.checkDescriptors();
        var names = new java.util.TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
        for (var parameter : parameters) {
            if (!names.add(parameter.name())) {
                throw new IllegalStateException("Duplicate locator parameter: " + parameter.name());
            }
        }
        fields.checkDescriptors();
        checkFields(List.of(keyField()), "key");
        checkFields(getSearchFields(false), "single-row search");
        checkFields(getSearchFields(true), "multi-row search");
        checkFields(resultFields, "result");
        for (String visible : getListVisibleFields()) {
            if (resultFields.stream().noneMatch(name -> name.equalsIgnoreCase(visible))) {
                throw new IllegalStateException("Locator '" + name() + "' visible field is absent from results: " + visible);
            }
        }
    }
    /** Reconnects each field to this descriptor after loading or copying. */
    @Override
    public void updateReferences() {
        super.updateReferences();
        fields.forEach(field -> field.setLocatorDef(this));
    }
    /** Preserves inherited defaults across assignment, cloning and clearing. */
    @Override
    public void assign(IDef source) {
        super.assign(source);
        if (source instanceof LocatorDef other) {
            setClassName(other.className);
            setSource(other.source);
            setKeyField(other.keyField);
            setForm(other.form);
            setWebForm(other.webForm);
            setMinimumSearchLength(other.minimumSearchLength);
            setMaximumResultCount(other.maximumResultCount);
        }
    }

    //  ● Parameters
    /** Adds or updates a named input supplied by the edited row. */
    public LocatorParameterDef addParameter(String name, DataFieldType dataType, String sourceField) {
        var parameter = parameters.findOrAdd(name);
        if (parameter == null) {
            throw new IllegalArgumentException("A locator parameter name is required.");
        }
        return parameter.setDataType(dataType).setSourceField(sourceField);
    }
    /** Returns the declared inputs in registration order. */
    @JsonProperty
    public DefList<LocatorParameterDef> parameters() {
        return parameters;
    }

    //  ● Field declarations
    /** Adds or updates a field by name and attaches it to this locator. */
    public LocatorFieldDef add(String name, DataFieldType dataType) {
        var field = fields.findOrAdd(name);
        if (field == null) {
            throw new IllegalArgumentException("A locator field name is required.");
        }
        field.setDataType(dataType);
        field.setLocatorDef(this);
        return field;
    }
    /** Adds or updates a string field. */
    public LocatorFieldDef add(String name) {
        return add(name, DataFieldType.String);
    }
    /** Declares string fields in the supplied order. */
    public void addFields(String... names) {
        for (String name : names) {
            add(name);
        }
    }
    /** Adds the names to both search modes. */
    public void addSearchFields(String... names) {
        addSingleRowSearchFields(names);
        addMultiRowSearchFields(names);
    }
    /** Adds distinct single-row search field names. */
    public void addSingleRowSearchFields(String... names) {
        addNames(singleRowSearchFields, names);
    }
    /** Adds distinct multi-row search field names. */
    public void addMultiRowSearchFields(String... names) {
        addNames(multiRowSearchFields, names);
    }
    /** Adds distinct result field names. */
    public void addResultFields(String... names) {
        addNames(resultFields, names);
    }
    /** Adds distinct visible list field names. */
    public void addListVisibleFields(String... names) {
        addNames(listVisibleFields, names);
    }

    //  ● Effective field selections
    /** Returns an independent selection, falling back to non-key string fields. */
    public List<String> getSearchFields(boolean isMultiRow) {
        if (isMultiRow && !multiRowSearchFields.isEmpty()) {
            return new ArrayList<>(multiRowSearchFields);
        }
        if (!singleRowSearchFields.isEmpty()) {
            return new ArrayList<>(singleRowSearchFields);
        }
        var result = new ArrayList<String>();
        for (var field : fields) {
            if (field.dataType() == DataFieldType.String && !keyField().equalsIgnoreCase(field.name())) {
                result.add(field.name());
            }
        }
        return result;
    }
    /** Returns the ordered union of both search modes. */
    public List<String> getAllSearchFields() {
        var result = new ArrayList<String>();
        addNames(result, getSearchFields(false).toArray(String[]::new));
        addNames(result, getSearchFields(true).toArray(String[]::new));
        return result;
    }
    /** Returns a copy of the declared result fields without adding the key. */
    public List<String> getResultFields() {
        return new ArrayList<>(resultFields);
    }
    /** Defaults to the effective multi-row search fields, then the result fields. */
    public List<String> getListVisibleFields() {
        if (!listVisibleFields.isEmpty()) {
            return new ArrayList<>(listVisibleFields);
        }
        var search = getSearchFields(true);
        return search.isEmpty() ? getResultFields() : search;
    }

    //  ● Properties
    /** Returns the locator implementation class. */
    public String className() {
        return className == null || className.isBlank() ? Locator.class.getName() : className;
    }
    /** Sets the locator implementation class. */
    public LocatorDef setClassName(String value) {
        if (!Objects.equals(className, value)) {
            className = value;
            notifyPropertyChanged("className");
        }
        return this;
    }
    /** Returns the table name or SELECT statement. */
    public String source() {
        return source == null || source.isBlank() ? name() : source;
    }
    /** Sets the table name or SELECT statement. */
    public LocatorDef setSource(String value) {
        if (!Objects.equals(source, value)) {
            source = value;
            notifyPropertyChanged("source");
        }
        return this;
    }
    /** Returns the record key column. */
    public String keyField() {
        return keyField == null || keyField.isBlank() ? "Id" : keyField;
    }
    /** Sets the record key column. */
    public LocatorDef setKeyField(String value) {
        if (!Objects.equals(keyField, value)) {
            keyField = value;
            notifyPropertyChanged("keyField");
        }
        return this;
    }
    /** Returns the related form name. */
    public String form() {
        return form == null || form.isBlank() ? name() : form;
    }
    /** Sets the related form name. */
    public LocatorDef setForm(String value) {
        if (!Objects.equals(form, value)) {
            form = value;
            notifyPropertyChanged("form");
        }
        return this;
    }
    /** Returns the related web form name. */
    public String webForm() {
        return webForm == null || webForm.isBlank() ? form() : webForm;
    }
    /** Sets the related web form name. */
    public LocatorDef setWebForm(String value) {
        if (!Objects.equals(webForm, value)) {
            webForm = value;
            notifyPropertyChanged("webForm");
        }
        return this;
    }
    /** Returns the ordering of search results. */
    public String orderBy() {
        return orderBy;
    }
    /** Sets the ordering of search results. */
    public LocatorDef setOrderBy(String value) {
        if (!Objects.equals(orderBy, value)) {
            orderBy = value;
            notifyPropertyChanged("orderBy");
        }
        return this;
    }
    /** Returns the minimum search text length. */
    public int minimumSearchLength() {
        return minimumSearchLength > 0 ? minimumSearchLength : Db.settings().locatorMinimumSearchTextLength();
    }
    /** Sets the minimum search text length. */
    public LocatorDef setMinimumSearchLength(int value) {
        if (minimumSearchLength != value) {
            minimumSearchLength = value;
            notifyPropertyChanged("minimumSearchLength");
        }
        return this;
    }
    /** Returns the maximum number of matching rows. */
    public int maximumResultCount() {
        return maximumResultCount > 0 ? maximumResultCount : Db.settings().locatorMaximumDropDownRows();
    }
    /** Sets the maximum number of matching rows. */
    public LocatorDef setMaximumResultCount(int value) {
        if (maximumResultCount != value) {
            maximumResultCount = value;
            notifyPropertyChanged("maximumResultCount");
        }
        return this;
    }
    /** Returns a copy of the allowed reference menu actions. */
    @JsonIgnore
    public EnumSet<LocatorActions> allowedActions() {
        return allowedActions.clone();
    }
    /** Copies the actions so subsequent caller changes cannot bypass notifications. */
    public LocatorDef setAllowedActions(EnumSet<LocatorActions> value) {
        if (!allowedActions.equals(Objects.requireNonNull(value, "value"))) {
            allowedActions = value.clone();
            notifyPropertyChanged("allowedActions");
        }
        return this;
    }

    //  ● Declared collections
    /** Returns the live collection of available field definitions. */
    @JsonProperty
    public DefList<LocatorFieldDef> fields() {
        return fields;
    }
    /** Returns the live list of declared single-row search fields. */
    @JsonProperty
    public List<String> singleRowSearchFields() {
        return singleRowSearchFields;
    }
    /** Returns the live list of declared multi-row search fields. */
    @JsonProperty
    public List<String> multiRowSearchFields() {
        return multiRowSearchFields;
    }
    /** Returns the live list of declared result fields. */
    @JsonProperty
    public List<String> resultFields() {
        return resultFields;
    }
    /** Returns the live list of declared visible list fields. */
    @JsonProperty
    public List<String> listVisibleFields() {
        return listVisibleFields;
    }

    //  ● JSON
    /** Writes the named C# flags including the composite All and empty None. */
    @JsonProperty("AllowedActions")
    public String jsonAllowedActions() {
        return formatActions(allowedActions);
    }
    /** Formats the flags shared by declarations and locator packets. */
    static String formatActions(EnumSet<LocatorActions> allowedActions) {
        if (allowedActions.equals(LocatorActions.all())) {
            return "All";
        }
        var names = new StringJoiner(", ").setEmptyValue("None");
        allowedActions.forEach(action -> names.add(action.name()));
        return names.toString();
    }
    /** Reads comma-separated action names without silently accepting unknown actions. */
    public void setJsonAllowedActions(String value) {
        setAllowedActions(parseActions(value));
    }
    /** Parses names or a mask shared by declarations and locator packets. */
    static EnumSet<LocatorActions> parseActions(String value) {
        Integer mask = JsonFlags.mask(value);
        if (mask != null) {
            return LocatorActions.fromMask(mask);
        }
        var actions = LocatorActions.none();
        if (value != null) {
            for (String part : value.split(",", -1)) {
                String name = part.strip();
                if (name.equalsIgnoreCase("All")) {
                    actions.addAll(LocatorActions.all());
                } else if (!name.equalsIgnoreCase("None")) {
                    var action = LocatorActions.all().stream().filter(item -> item.name().equalsIgnoreCase(name))
                            .findFirst().orElseThrow(() -> new IllegalArgumentException("Unknown locator action: " + name));
                    actions.add(action);
                }
            }
        }
        return actions;
    }
}
