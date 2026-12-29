/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.webapi.remoteoperations;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import minierp.lib.AppSettings;
import minierp.lib.MiniErpCommands;
import minierp.lib.MiniErpForms;
import tripous.Command;
import tripous.Json;
import tripous.JsonOptions;
import tripous.Strings;
import tripous.data.Config;
import tripous.data.DataRegistry;
import tripous.data.LocatorDef;
import tripous.data.LookupDef;
import tripous.data.ModuleDef;
import tripous.data.TableDef;
import tripous.remoteops.*;

/** Exports the definitions available to one authenticated Mini ERP desktop session. */
@RemoteOperationName("App.GetDesktopRegistry")
public final class GetDesktopRegistryOperation extends RemoteOperation {
    private static final JsonOptions clientOptions = createClientOptions();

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
    /** Creates a detached JSON value without exposing server-only descriptor properties. */
    private static Object clientValue(Object value) {
        return Json.deserialize(Json.serialize(value, clientOptions), Object.class);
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
    public RemoteResponse execute(RemoteRequest request) throws SQLException {
        var user = userContext() == null ? null : userContext().currentUser();
        if (user == null || !user.isActive())
            throw new SecurityException("An active session is required.");

        var available = new ArrayList<Map<String, Object>>();
        var modules = new ArrayList<ModuleDef>();
        var lookups = new LinkedHashSet<LookupDef>();
        var locators = new LinkedHashSet<LocatorDef>();
        for (var form : MiniErpForms.create()) {
            var module = DataRegistry.modules().get(form.name());
            if (!module.canAccess(user))
                continue;
            available.add(Map.of("Name", module.name(), "TitleKey", module.titleKey(), "Group", form.group(),
                    "IsReadOnly", form.isReadOnly(), "Module", module.name()));
            modules.add(module);
            collectReferences(module.table(), lookups, locators);
        }
        var packet = Map.of("Forms", available, "Modules", modules, "Lookups", lookups, "Locators", locators);
        var result = new RemoteResponse();
        result.setResult("Registry", clientValue(packet));
        result.setResult("Commands", MiniErpCommands.create(true).stream()
                .filter(definition -> new Command(definition).canAccess(userContext())).toList());
        var views = DataRegistry.selectViews().stream().filter(view -> view.canAccess(user)).toList();
        result.setResult("SelectViews", clientValue(views));
        String dashboard = Config.getValue(AppSettings.OpenDashboardOnStartup, userContext());
        result.setResult("OpenDashboard", Boolean.parseBoolean(Strings.trim(dashboard)));
        result.setResult("UserLevel", user.userLevel().name());
        result.setResult("CultureCode", user.cultureCode());
        result.setResult("CanAdminister", user.isAdmin() || user.isGod());
        return result;
    }
}
