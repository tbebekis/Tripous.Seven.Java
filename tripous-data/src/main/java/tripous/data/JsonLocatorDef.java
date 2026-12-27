/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.JsonIgnore;
import tripous.JsonProperty;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

/** Describes the effective search and result fields exposed to a locator client. */
public class JsonLocatorDef {
    private String name = "";
    private String keyField = "Id";
    private EnumSet<LocatorActions> allowedActions = LocatorActions.all();
    private String form = "";
    private String webForm = "";
    private int minimumSearchLength;
    private int maximumResultCount;
    private JsonLocatorMapPlan mapPlan;
    private List<LocatorParameterDef> parameters = new ArrayList<>();
    private List<JsonLocatorField> fields = new ArrayList<>();
    private List<String> singleRowSearchFields = new ArrayList<>();
    private List<String> multiRowSearchFields = new ArrayList<>();
    private List<String> resultFields = new ArrayList<>();
    private List<String> listVisibleFields = new ArrayList<>();

    //  ● Construction
    /** Creates an empty packet for JSON input. */
    public JsonLocatorDef() {
    }
    /** Copies effective lists and adds an omitted key to the result only. */
    public JsonLocatorDef(LocatorDef source) {
        if (source != null) {
            name = source.name();
            keyField = source.keyField();
            form = source.form();
            webForm = source.webForm();
            allowedActions = source.allowedActions();
            minimumSearchLength = source.minimumSearchLength();
            maximumResultCount = source.maximumResultCount();
            singleRowSearchFields.addAll(source.getSearchFields(false));
            multiRowSearchFields.addAll(source.getSearchFields(true));
            resultFields.addAll(source.getResultFields());
            if (resultFields.stream().noneMatch(keyField::equalsIgnoreCase)) {
                resultFields.addFirst(keyField);
            }
            listVisibleFields.addAll(source.getListVisibleFields());
            for (var parameter : source.parameters()) {
                parameters.add((LocatorParameterDef) parameter.clone());
            }
            for (var field : source.fields()) {
                fields.add(new JsonLocatorField(field));
            }
        }
    }
    /** Attaches the mapping for a particular reference field. */
    public JsonLocatorDef(LocatorDef source, LocatorMapPlan plan) {
        this(source);
        mapPlan = new JsonLocatorMapPlan(plan);
    }

    //  ● Properties
    /** Returns the name. */
    public String name() {
        return name;
    }
    /** Sets the name. */
    public void setName(String value) {
        name = value;
    }
    /** Returns the key field. */
    public String keyField() {
        return keyField;
    }
    /** Sets the key field. */
    public void setKeyField(String value) {
        keyField = value;
    }
    /** Returns the allowed actions. */
    @JsonIgnore
    public EnumSet<LocatorActions> allowedActions() {
        return allowedActions.clone();
    }
    /** Sets the allowed actions. */
    @JsonIgnore
    public void setAllowedActions(EnumSet<LocatorActions> value) {
        allowedActions = value.clone();
    }
    /** Returns the form. */
    public String form() {
        return form;
    }
    /** Sets the form. */
    public void setForm(String value) {
        form = value;
    }
    /** Returns the web form. */
    public String webForm() {
        return webForm;
    }
    /** Sets the web form. */
    public void setWebForm(String value) {
        webForm = value;
    }
    /** Returns the minimum search length. */
    public int minimumSearchLength() {
        return minimumSearchLength;
    }
    /** Sets the minimum search length. */
    public void setMinimumSearchLength(int value) {
        minimumSearchLength = value;
    }
    /** Returns the maximum result count. */
    public int maximumResultCount() {
        return maximumResultCount;
    }
    /** Sets the maximum result count. */
    public void setMaximumResultCount(int value) {
        maximumResultCount = value;
    }
    /** Returns the locator mapping plan. */
    public JsonLocatorMapPlan mapPlan() {
        return mapPlan;
    }
    /** Sets the locator mapping plan. */
    public void setMapPlan(JsonLocatorMapPlan value) {
        mapPlan = value;
    }
    /** Returns the input declarations without current row values. */
    public List<LocatorParameterDef> parameters() {
        return parameters;
    }
    /** Restores the input declarations. */
    public void setParameters(List<LocatorParameterDef> value) {
        parameters = value;
    }
    /** Returns the fields. */
    public List<JsonLocatorField> fields() {
        return fields;
    }
    /** Sets the fields. */
    public void setFields(List<JsonLocatorField> value) {
        fields = value;
    }
    /** Returns the single-row search fields. */
    public List<String> singleRowSearchFields() {
        return singleRowSearchFields;
    }
    /** Sets the single-row search fields. */
    public void setSingleRowSearchFields(List<String> value) {
        singleRowSearchFields = value;
    }
    /** Returns the multi-row search fields. */
    public List<String> multiRowSearchFields() {
        return multiRowSearchFields;
    }
    /** Sets the multi-row search fields. */
    public void setMultiRowSearchFields(List<String> value) {
        multiRowSearchFields = value;
    }
    /** Returns the result fields. */
    public List<String> resultFields() {
        return resultFields;
    }
    /** Sets the result fields. */
    public void setResultFields(List<String> value) {
        resultFields = value;
    }
    /** Returns the fields displayed in the result list. */
    public List<String> listVisibleFields() {
        return listVisibleFields;
    }
    /** Sets the fields displayed in the result list. */
    public void setListVisibleFields(List<String> value) {
        listVisibleFields = value;
    }

    //  ● JSON
    /** Writes the named action flags shared with locator declarations. */
    @JsonProperty("AllowedActions")
    public String jsonAllowedActions() {
        return LocatorDef.formatActions(allowedActions);
    }
    /** Restores the allowed menu actions. */
    public void setJsonAllowedActions(String value) {
        allowedActions = LocatorDef.parseActions(value);
    }
}
