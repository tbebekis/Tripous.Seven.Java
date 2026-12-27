/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;

/** Carries the locator name and application values for one execution. */
public class LocatorContext {
    private String locatorName;
    private Map<String, Object> parameters = Map.of();
    private final Map<String, Object> params = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

    //  ● Construction
    /** Creates an unnamed context. */
    public LocatorContext() {
    }
    /** Creates a context for a registered locator. */
    public LocatorContext(String locatorName) {
        this.locatorName = locatorName;
    }

    //  ● Row bindings
    /** Captures scalar inputs separately from the legacy local row references. */
    public static LocatorContext fromRow(LocatorDef definition, DataRow row) {
        var context = new LocatorContext(definition.name());
        if (row != null) {
            context.params.put("Row", row);
            context.params.put("DataRow", row);
        }
        context.parameters = context.readInputs(definition);
        context.params.putAll(context.parameters);
        return context;
    }
    /** Explicit inputs take precedence over local work-row defaults. */
    private Map<String, Object> readInputs(LocatorDef definition) {
        if (definition.parameters().isEmpty()) {
            return Map.of();
        }
        var values = new TreeMap<String, Object>(String.CASE_INSENSITIVE_ORDER);
        Object source = params.getOrDefault("Row", params.get("DataRow"));
        for (var parameter : definition.parameters()) {
            parameter.checkDescriptor();
            String name = parameter.name();
            Object value = !params.containsKey(name) && source instanceof DataRow row
                    ? row.get(parameter.sourceField()) : params.get(name);
            values.put(name, parameter.convert(value));
        }
        return Collections.unmodifiableMap(values);
    }
    /** Keeps converted input local to this execution and declines incomplete searches. */
    LocatorContext bind(LocatorDef definition) {
        var values = readInputs(definition);
        if (values.containsValue(null)) {
            return null;
        }
        if (parameters.equals(values) && values.entrySet().stream()
                .allMatch(entry -> entry.getValue().equals(params.get(entry.getKey())))) {
            return this;
        }
        var bound = new LocatorContext(locatorName);
        bound.params.putAll(params);
        bound.params.putAll(values);
        bound.parameters = values;
        return bound;
    }
    /** Returns only the captured inputs suitable for the remote Parameters object. */
    public Map<String, Object> parameters() {
        return parameters;
    }
    /** Checks whether a pending result still belongs to the same input values. */
    public boolean matches(LocatorDef definition, DataRow row) {
        if (parameters.isEmpty()) {
            return definition.parameters().isEmpty();
        }
        try {
            return parameters.equals(fromRow(definition, row).parameters);
        } catch (IllegalArgumentException | java.time.DateTimeException changedInput) {
            return false;
        }
    }

    //  ● Properties
    /** Returns the registered locator name. */
    public String locatorName() {
        return locatorName;
    }
    /** Sets the registered locator name. */
    public void setLocatorName(String value) {
        locatorName = value;
    }
    /** Returns live case-insensitive parameters. ConnectionName selects the store. */
    public Map<String, Object> params() {
        return params;
    }
}
