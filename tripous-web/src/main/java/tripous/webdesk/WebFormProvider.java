/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.webdesk;

import tripous.Strings;
import tripous.data.DataRegistry;
import tripous.data.SelectDef;
import tripous.data.SqlFilterDef;

import java.util.Objects;

/** Creates a separate browser packet for each WebDesk form request. */
public abstract class WebFormProvider {
    //  ● Select metadata
    /** Copies public filter metadata without transferring values or SQL. */
    private static WebFormSelectFilterPacket createFilterPacket(SqlFilterDef filter) {
        return new WebFormSelectFilterPacket().setName(filter.name()).setTitleKey(filter.titleKey())
                .setTitle(filter.title()).setFieldName(filter.fieldName()).setFilterDataType(filter.filterDataType().name())
                .setBoolOp(filter.boolOp().name()).setConditionOp(filter.conditionOp().name());
    }
    /** Preserves filter order and the query's filter policy. */
    private static WebFormSelectPacket createSelectPacket(SelectDef select) {
        var result = new WebFormSelectPacket().setName(select.name()).setTitleKey(select.titleKey())
                .setTitle(select.title()).setUseFilters(select.useFilters());
        for (var filter : select.filterDefs()) {
            result.filters().add(createFilterPacket(filter));
        }
        return result;
    }
    /** Remote hosts can supply their own selects when no local module is registered. */
    private static void addSelectList(WebFormProviderPacket packet, WebFormDef form) {
        if (!Strings.isBlank(form.module())) {
            var module = DataRegistry.modules().find(form.module());
            if (module != null) {
                for (var select : module.selectList()) {
                    packet.selectList().add(createSelectPacket(select));
                }
            }
        }
    }

    //  ● Construction
    /** Initializes a provider that can be registered or executed directly. */
    protected WebFormProvider() {
    }

    //  ● Rendering
    /** Resolves the name declared on the concrete provider class. */
    protected String getName() {
        var attribute = getClass().getDeclaredAnnotation(WebFormProviderAttribute.class);
        return attribute == null ? "" : attribute.value();
    }
    /** Renders the HTML fragment for this request. */
    protected abstract String getHtml(WebFormProviderContext context);
    /** Copies the browser-facing form properties and attaches the rendered fragment. */
    protected WebFormProviderPacket createPacket(WebFormProviderContext context) {
        var form = context.form();
        var result = new WebFormProviderPacket().setName(form.name()).setTitleKey(form.titleKey())
                .setTitle(form.title()).setModule(form.module()).setViewName(form.viewName())
                .setItemViewName(form.itemViewName()).setGroup(form.group()).setReadOnly(form.isReadOnly())
                .setCustom(form.isCustom()).setJsFormClassType(form.jsFormClassType())
                .setJsDataModuleClassType(form.jsDataModuleClassType());
        result.cssFiles().addAll(form.cssFiles());
        result.javaScriptFiles().addAll(form.javaScriptFiles());
        addSelectList(result, form);
        result.setHtml(getHtml(context));
        return result;
    }
    /** Builds a packet for an already authorized request. */
    public WebFormProviderPacket execute(WebFormProviderContext context) {
        return createPacket(Objects.requireNonNull(context, "context"));
    }

    //  ● Properties
    /** Returns the target form name, or an empty string for an unnamed provider. */
    public String name() {
        return getName();
    }
}
