/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.webapi.remoteoperations;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import minicrm.lib.MiniCrmCommands;
import tripous.Command;
import tripous.Json;
import tripous.JsonOptions;
import tripous.data.DataRegistry;
import tripous.data.LocatorDef;
import tripous.data.LookupDef;
import tripous.data.ModuleDef;
import tripous.data.TableDef;
import tripous.remoteops.*;

/** Exports the definitions available to one authenticated Mini CRM desktop session. */
@RemoteOperationName("App.GetDesktopRegistry")
public final class GetDesktopRegistryOperation extends RemoteOperation {
    private static final List<Form> forms = List.of(
            new Form("SysLog", "System", true),
            new Form("SysAppUsers", "System", false),
            new Form("SysLang", "System", false),
            new Form("SysNumberSeries", "Setup", false),
            new Form("ActivityType", "Setup", false),
            new Form("Customer", "CRM", false),
            new Form("Contact", "CRM", false),
            new Form("Activity", "CRM", false));
    private static final JsonOptions clientOptions = createClientOptions();

    /** Identifies an exposed form independently of the desktop toolkit. */
    private record Form(String name, String group, boolean readOnly) {
    }

    //  ● Client definitions
    /** Omits server implementation details and initial filter values at every depth. */
    private static JsonOptions createClientOptions() {
        var options = new JsonOptions();
        options.setFormatted(false);
        options.excludeProperties().addAll(List.of("SqlText", "ConnectionName", "ClassName", "ProviderClassName",
                "DesktopControlClassName", "WebViewName", "WebForm", "Source", "OrderBy", "EnumTypeName",
                "Tag", "Expression", "DefaultValue", "Value", "Value2"));
        return options;
    }
    /** Resolves names case-insensitively and preserves first use across the full detail tree. */
    private static void collectReferences(TableDef table, Set<LookupDef> lookups, Set<LocatorDef> locators) {
        for (var field : table.fields()) {
            if (field.isLookup())
                lookups.add(DataRegistry.lookups().get(field.lookupSource()));
            if (field.isLocator())
                locators.add(DataRegistry.locators().get(field.locator()));
        }
        for (var detail : table.details())
            collectReferences(detail, lookups, locators);
    }

    //  ● Construction
    /** Creates the handler for App.GetDesktopRegistry. */
    public GetDesktopRegistryOperation() {
    }

    //  ● Execution
    /** Filters modules and commands separately and sends a detached registry object. */
    @Override
    public RemoteResponse execute(RemoteRequest request) {
        var user = userContext() == null ? null : userContext().currentUser();
        if (user == null || !user.isActive())
            throw new SecurityException("An active session is required.");

        var available = new ArrayList<Map<String, Object>>();
        var modules = new ArrayList<ModuleDef>();
        var lookups = new LinkedHashSet<LookupDef>();
        var locators = new LinkedHashSet<LocatorDef>();
        for (var form : forms) {
            var module = DataRegistry.modules().get(form.name());
            if (!module.canAccess(user))
                continue;
            available.add(Map.of("Name", module.name(), "TitleKey", module.titleKey(), "Group", form.group(),
                    "IsReadOnly", form.readOnly(), "Module", module.name()));
            modules.add(module);
            collectReferences(module.table(), lookups, locators);
        }
        var packet = Map.of("Forms", available, "Modules", modules, "Lookups", lookups, "Locators", locators);
        var result = new RemoteResponse();
        result.setResult("Registry", Json.deserialize(Json.serialize(packet, clientOptions), Object.class));
        result.setResult("Commands", MiniCrmCommands.create(true).stream()
                .filter(definition -> new Command(definition).canAccess(userContext())).toList());
        return result;
    }
}
