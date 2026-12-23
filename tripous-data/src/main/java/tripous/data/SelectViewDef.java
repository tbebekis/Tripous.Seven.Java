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
import tripous.TypeStore;
import tripous.UserContext;
import tripous.UserLevel;

import java.util.Objects;

/** Describes an independent query and the access required to create its view. */
public class SelectViewDef extends BaseDef {
    private UserLevel securityLevel = UserLevel.None;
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
    /** Checks the required level using the shared access hierarchy. */
    public boolean canAccess(AppUser user) {
        return UserLevel.canAccess(user, securityLevel);
    }
    /** Returns the single required level. None allows anonymous access. */
    public UserLevel securityLevel() {
        return securityLevel;
    }
    /** Sets the level required for access. */
    public SelectViewDef setSecurityLevel(UserLevel value) {
        Objects.requireNonNull(value, "securityLevel");
        if (securityLevel != value) {
            securityLevel = value;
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
}
