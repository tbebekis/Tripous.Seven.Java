/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.BaseDef;
import tripous.JsonIgnore;
import tripous.JsonProperty;
import tripous.UserContext;
import tripous.UserLevel;

import java.util.EnumSet;
import java.util.Objects;
import java.util.StringJoiner;
import java.util.function.BiConsumer;

/** Describes a configuration property independently of the values stored for each owner. */
public class ConfigPropertyDef extends BaseDef {
    private String groupName;
    private EnumSet<UserLevel> securityLevel = EnumSet.noneOf(UserLevel.class);
    private ConfigValueKind kind = ConfigValueKind.String;
    private String defaultValue;
    private EnumSet<ConfigScope> scopes = EnumSet.allOf(ConfigScope.class);
    private String typeName;
    private String editorClassName;
    private BiConsumer<ConfigPropertyDef, String> applyValueFunc;

    //  ● Flag conversion
    /** Writes C# flag names in declaration order. */
    private static String flagNames(EnumSet<?> flags) {
        var names = new StringJoiner(", ").setEmptyValue("None");
        for (var flag : flags) {
            names.add(flag.name());
        }
        return names.toString();
    }
    /** Parses named flags without silently dropping unknown requirements. */
    private static <E extends Enum<E>> EnumSet<E> parseFlags(Class<E> type, String value) {
        var result = EnumSet.noneOf(type);
        if (value == null || value.equalsIgnoreCase("None")) {
            return result;
        }
        for (String part : value.split(",", -1)) {
            String name = part.strip();
            E match = null;
            for (E flag : type.getEnumConstants()) {
                if (flag.name().equalsIgnoreCase(name)) {
                    match = flag;
                    break;
                }
            }
            if (match == null) {
                throw new IllegalArgumentException("Unknown " + type.getSimpleName() + " flag: " + name);
            }
            result.add(match);
        }
        return result;
    }

    //  ● Construction
    /** Creates a string property available at all scopes without a level requirement. */
    public ConfigPropertyDef() {
    }

    //  ● Validation and access
    /** Returns whether this property accepts values at the specified scope. */
    public boolean supportsScope(ConfigScope scope) {
        return scopes.contains(scope);
    }
    /** Requires a name, a value kind and at least one supported scope. */
    @Override
    public void checkDescriptor() {
        super.checkDescriptor();
        if (kind == null) {
            throw new IllegalStateException("Configuration property '" + name() + "' requires a value kind.");
        }
        if (scopes.isEmpty()) {
            throw new IllegalStateException("Configuration property '" + name() + "' requires at least one scope.");
        }
    }
    /** Checks all required levels. Admin includes User, User includes Guest and God has full access. */
    public boolean canAccess(UserContext context) {
        var user = context == null ? null : context.currentUser();
        if (user == null) {
            return securityLevel.isEmpty();
        }
        if (user.isGod()) {
            return true;
        }
        var levels = user.userLevel();
        if (levels.contains(UserLevel.Admin)) {
            levels.add(UserLevel.User);
        }
        if (levels.contains(UserLevel.User)) {
            levels.add(UserLevel.Guest);
        }
        return levels.containsAll(securityLevel);
    }

    //  ● Properties
    /** Returns the group shown in configuration dialogs. */
    public String groupName() {
        return groupName;
    }
    /** Sets the display group. */
    public ConfigPropertyDef setGroupName(String value) {
        groupName = value;
        return this;
    }
    /** Returns a copy of the required levels. An empty set allows anonymous access. */
    @JsonIgnore
    public EnumSet<UserLevel> securityLevel() {
        return securityLevel.clone();
    }
    /** Requires all supplied levels, treating None as zero. */
    public ConfigPropertyDef setSecurityLevel(EnumSet<UserLevel> value) {
        securityLevel = Objects.requireNonNull(value, "value").clone();
        securityLevel.remove(UserLevel.None);
        return this;
    }
    /** Returns the value classification. */
    public ConfigValueKind kind() {
        return kind;
    }
    /** Sets the value classification without converting the default value. */
    public ConfigPropertyDef setKind(ConfigValueKind value) {
        kind = value;
        return this;
    }
    /** Returns the fallback when no applicable stored value exists. */
    public String defaultValue() {
        return defaultValue;
    }
    /** Sets the fallback value. */
    public ConfigPropertyDef setDefaultValue(String value) {
        defaultValue = value;
        return this;
    }
    /** Returns a copy of the supported scopes. */
    @JsonIgnore
    public EnumSet<ConfigScope> scopes() {
        return scopes.clone();
    }
    /** Sets the supported scopes. */
    public ConfigPropertyDef setScopes(EnumSet<ConfigScope> value) {
        scopes = Objects.requireNonNull(value, "value").clone();
        return this;
    }
    /** Returns the lookup, enum or object type name. */
    public String typeName() {
        return typeName;
    }
    /** Sets the lookup, enum or object type name. */
    public ConfigPropertyDef setTypeName(String value) {
        typeName = value;
        return this;
    }
    /** Returns the optional desktop editor class name. */
    public String editorClassName() {
        return editorClassName;
    }
    /** Sets the optional desktop editor class name. */
    public ConfigPropertyDef setEditorClassName(String value) {
        editorClassName = value;
        return this;
    }
    /** Returns the runtime callback for a successfully saved value. */
    @JsonIgnore
    public BiConsumer<ConfigPropertyDef, String> applyValueFunc() {
        return applyValueFunc;
    }
    /** Sets the runtime callback without serializing it. */
    public ConfigPropertyDef setApplyValueFunc(BiConsumer<ConfigPropertyDef, String> value) {
        applyValueFunc = value;
        return this;
    }

    //  ● JSON compatibility
    /** Writes the C# UserLevel flags. */
    @JsonProperty("SecurityLevel")
    public String jsonSecurityLevel() {
        return flagNames(securityLevel);
    }
    /** Reads the C# UserLevel flags. */
    public void setJsonSecurityLevel(String value) {
        setSecurityLevel(parseFlags(UserLevel.class, value));
    }
    /** Writes the C# ConfigScopeFlags representation. */
    @JsonProperty("Scopes")
    public String jsonScopes() {
        return scopes.size() == ConfigScope.values().length ? "All" : flagNames(scopes);
    }
    /** Reads named scopes independently of the numeric database IDs. */
    public void setJsonScopes(String value) {
        setScopes("All".equalsIgnoreCase(value) ? EnumSet.allOf(ConfigScope.class)
                : parseFlags(ConfigScope.class, value));
    }
}
