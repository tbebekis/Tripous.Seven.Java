/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.lib;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import tripous.Json;
import tripous.Strings;
import tripous.UserContext;
import tripous.data.*;

/** Exposes only the settings and scopes available to the authenticated user. */
public final class AppSettings {
    public static final String Theme = "Ui.Theme";
    public static final String DefaultActivityType = "MiniCrm.DefaultActivityTypeId";
    private static final List<String> themes = List.of("Default", "Light", "Dark", "Slate", "Forest", "Coffee");

    //  ● Access
    /** Requires an active account and administrative access for shared scopes. */
    private static boolean canEdit(ConfigScope scope, UserContext context) {
        var user = context == null ? null : context.currentUser();
        if (scope == null || user == null || !user.isActive() || Strings.isBlank(user.id())) {
            return false;
        }
        return scope == ConfigScope.User || (user.isAdmin() || user.isGod())
                && (scope == ConfigScope.System || !Strings.isBlank(context.companyId()));
    }
    /** Applies the application allowlist after checking the registered descriptor. */
    private static boolean isAvailable(ConfigPropertyDef def, UserContext context, ConfigScope scope, boolean local) {
        if (def == null || !def.supportsScope(scope) || !def.canAccess(context)) {
            return false;
        }
        return Theme.equals(def.name()) && scope == ConfigScope.User || DefaultActivityType.equals(def.name())
                || local && "UseUsers".equals(def.name());
    }
    /** Builds a list of the currently valid lookup keys. */
    private static Map<String, String> choices(ConfigPropertyDef def) throws SQLException {
        var result = new LinkedHashMap<String, String>();
        for (var item : DataRegistry.lookups().get(def.typeName()).create().getList()) {
            if (!item.isNullItem()) {
                result.put(item.value().toString(), item.displayText());
            }
        }
        return result;
    }
    /** Resolves a missing value through the broader scopes. */
    private static String value(ConfigPropertyDef def, ConfigScope scope, UserContext context) throws SQLException {
        String value = Config.getValue(def.name(), scope, context);
        if (value == null || value.isEmpty()) {
            value = switch (scope) {
                case User -> Config.getValue(def.name(), context);
                case Company -> Config.getValue(def.name(), ConfigScope.System, context);
                case System -> null;
            };
        }
        return value == null || value.isEmpty() ? def.defaultValue() : value;
    }
    /** Checks a submitted setting against its server definition. */
    private static void validate(ConfigPropertyDef def, String value) throws SQLException {
        if (def.kind() == ConfigValueKind.Object && Strings.isBlank(def.editorClassName())) {
            throw new SecurityException("The requested setting is read-only.");
        }
        if (def.kind() != ConfigValueKind.Object && value != null && value.length() > 512) {
            throw new IllegalArgumentException("Invalid value for '" + def.titleKey() + "'.");
        }
        if (def.kind() == ConfigValueKind.Boolean) {
            String text = Strings.trim(value);
            if (!"true".equalsIgnoreCase(text) && !"false".equalsIgnoreCase(text)) {
                throw new IllegalArgumentException("Invalid value for '" + def.titleKey() + "'.");
            }
        }
        if (Theme.equals(def.name()) && (value == null || !themes.contains(value))) {
            throw new IllegalArgumentException("Invalid theme.");
        }
        if (def.kind() == ConfigValueKind.Lookup && !choices(def).containsKey(value)) {
            throw new IllegalArgumentException("Invalid choice for '" + def.titleKey() + "'.");
        }
    }

    //  ● Construction
    /** Prevents instantiation. */
    private AppSettings() {
    }

    //  ● Preferences
    /** Returns the immutable theme names shared with the desktop client. */
    public static List<String> themes() {
        return themes;
    }
    /** Registers the desktop theme for user settings and system fallback. */
    public static void registerDesktopPreferences() {
        var def = DataRegistry.addConfigProperty(Theme);
        def.setTitleKey("Theme");
        def.setGroupName("Appearance").setKind(ConfigValueKind.String)
                .setScopes(EnumSet.of(ConfigScope.System, ConfigScope.User)).setDefaultValue("Dark");
    }

    //  ● Dialog packets
    /** Exports shared settings. */
    public static String loadJson(UserContext context) throws SQLException {
        return loadJson(context, false);
    }
    /** Includes local preferences only when requested by the host. */
    public static String loadJson(UserContext context, boolean includeLocalSettings) throws SQLException {
        var packet = new ConfigDialogPacket();
        for (var scope : List.of(ConfigScope.User, ConfigScope.Company, ConfigScope.System)) {
            if (canEdit(scope, context)) {
                var entries = new ArrayList<ConfigDialogEntry>();
                for (var def : DataRegistry.configProperties()) {
                    if (isAvailable(def, context, scope, includeLocalSettings)) {
                        var items = def.kind() == ConfigValueKind.Lookup ? choices(def) : null;
                        entries.add(new ConfigDialogEntry(def, value(def, scope, context), items));
                    }
                }
                packet.scopes().put(scope, entries.toArray(ConfigDialogEntry[]::new));
            }
        }
        return Json.serialize(packet);
    }
    /** Applies changes to shared settings. */
    public static void saveJson(String text, UserContext context) throws SQLException {
        saveJson(text, context, false);
    }
    /** Validates the entire submitted set before the first write. */
    public static void saveJson(String text, UserContext context, boolean includeLocalSettings) throws SQLException {
        var changes = Json.deserialize(text, ConfigDialogChanges.class);
        if (changes == null || changes.values() == null || !canEdit(changes.scope(), context)) {
            throw new SecurityException("Access denied to the selected settings scope.");
        }
        for (var entry : changes.values().entrySet()) {
            var def = DataRegistry.configProperties().find(entry.getKey());
            if (!isAvailable(def, context, changes.scope(), includeLocalSettings)) {
                throw new SecurityException("Access denied to the requested setting.");
            }
            validate(def, entry.getValue());
        }
        for (var entry : changes.values().entrySet()) {
            Config.setValue(entry.getKey(), entry.getValue(), changes.scope(), context);
        }
    }
}
