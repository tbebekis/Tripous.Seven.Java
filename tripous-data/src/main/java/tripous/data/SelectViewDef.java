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
import tripous.JsonIgnore;
import tripous.JsonProperty;
import tripous.TypeStore;
import tripous.UserContext;
import tripous.UserLevel;

import java.util.EnumSet;
import java.util.Objects;
import java.util.StringJoiner;

/** Describes an independent query and the access required to create its view. */
public class SelectViewDef extends BaseDef {
    private EnumSet<UserLevel> securityLevel = EnumSet.noneOf(UserLevel.class);
    private SelectDef select;
    private String className;
    private String connectionName;

    //  ● Construction
    /** Creates an unrestricted definition without a query. */
    public SelectViewDef() {
    }

    //  ● Descriptors
    /** Requires a named SELECT with SQL and valid filter declarations. */
    @Override
    public void checkDescriptor() {
        super.checkDescriptor();
        if (select == null || select.sqlText() == null || select.sqlText().isBlank()) {
            throw new IllegalStateException("Select view '" + name() + "' requires a SELECT statement.");
        }
        select.checkDescriptor();
    }
    /** Copies the query and its filter declarations. */
    @Override
    public SelectViewDef clone() {
        return (SelectViewDef) super.clone();
    }

    //  ● View creation
    /** Creates a view without a user context. */
    public SelectView create() {
        return create(null);
    }
    /** Checks access and the query before constructing a view. */
    public SelectView create(UserContext context) {
        if (!canAccess(context == null ? null : context.currentUser())) {
            throw new SecurityException("Access denied to select view '" + name() + "'.");
        }
        checkDescriptor();
        var view = className == null || className.isBlank()
                ? new SelectView() : TypeStore.createInstance(className, SelectView.class);
        view.setDefinition(this);
        return view;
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
    /** Returns a copy of the required levels. */
    @JsonIgnore
    public EnumSet<UserLevel> securityLevel() {
        return securityLevel.clone();
    }
    /** Requires a single level, or none for unrestricted access. */
    public SelectViewDef setSecurityLevel(UserLevel value) {
        return setSecurityLevel(EnumSet.of(value));
    }
    /** Requires all supplied flags and treats None as zero. */
    public SelectViewDef setSecurityLevel(EnumSet<UserLevel> value) {
        var next = value.clone();
        next.remove(UserLevel.None);
        if (!securityLevel.equals(next)) {
            securityLevel = next;
            notifyPropertyChanged("securityLevel");
        }
        return this;
    }

    //  ● Properties
    /** Returns the query and its filters. */
    public SelectDef select() {
        return select;
    }
    /** Sets the query and its filters. */
    public SelectViewDef setSelect(SelectDef value) {
        if (!Objects.equals(select, value)) {
            select = value;
            notifyPropertyChanged("select");
        }
        return this;
    }
    /** Returns the optional registered view class name. */
    public String className() {
        return className;
    }
    /** Sets the optional registered view class name. */
    public SelectViewDef setClassName(String value) {
        if (!Objects.equals(className, value)) {
            className = value;
            notifyPropertyChanged("className");
        }
        return this;
    }
    /** Returns the optional connection name. */
    public String connectionName() {
        return connectionName;
    }
    /** Sets the optional connection name. */
    public SelectViewDef setConnectionName(String value) {
        if (!Objects.equals(connectionName, value)) {
            connectionName = value;
            notifyPropertyChanged("connectionName");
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
