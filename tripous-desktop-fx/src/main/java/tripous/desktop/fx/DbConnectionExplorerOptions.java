/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import javafx.beans.property.SimpleBooleanProperty;

/** Controls the visible actions and permissions of a database connection explorer. */
public class DbConnectionExplorerOptions {
    final SimpleBooleanProperty allowAddConnections = new SimpleBooleanProperty(false);
    final SimpleBooleanProperty allowEditConnections = new SimpleBooleanProperty(false);
    final SimpleBooleanProperty allowDeleteConnections = new SimpleBooleanProperty(false);
    private boolean allowCreateDatabases;
    private boolean persistConnectionChanges;
    final SimpleBooleanProperty showToolBar = new SimpleBooleanProperty(true);

    //  ● Construction
    /** Shows the toolbar with all connection and database changes disabled. */
    public DbConnectionExplorerOptions() {
    }

    //  ● Properties
    /** Reports whether the host enables adding connection definitions. */
    public boolean allowAddConnections() {
        return allowAddConnections.get();
    }
    /** Enables or disables adding connection definitions. */
    public DbConnectionExplorerOptions setAllowAddConnections(boolean value) {
        allowAddConnections.set(value);
        return this;
    }
    /** Reports whether the host enables editing connection definitions. */
    public boolean allowEditConnections() {
        return allowEditConnections.get();
    }
    /** Enables or disables editing connection definitions. */
    public DbConnectionExplorerOptions setAllowEditConnections(boolean value) {
        allowEditConnections.set(value);
        return this;
    }
    /** Reports whether the host enables deleting connection definitions. */
    public boolean allowDeleteConnections() {
        return allowDeleteConnections.get();
    }
    /** Enables or disables deleting connection definitions. */
    public DbConnectionExplorerOptions setAllowDeleteConnections(boolean value) {
        allowDeleteConnections.set(value);
        return this;
    }
    /** Reports whether the host enables creating physical databases where supported. */
    public boolean allowCreateDatabases() {
        return allowCreateDatabases;
    }
    /** Enables or disables creating physical databases where supported. */
    public DbConnectionExplorerOptions setAllowCreateDatabases(boolean value) {
        allowCreateDatabases = value;
        return this;
    }
    /** Reports whether the host enables saving connection changes to the configured storage. */
    public boolean persistConnectionChanges() {
        return persistConnectionChanges;
    }
    /** Enables or disables saving connection changes to the configured storage. */
    public DbConnectionExplorerOptions setPersistConnectionChanges(boolean value) {
        persistConnectionChanges = value;
        return this;
    }
    /** Reports whether the host enables displaying the toolbar. */
    public boolean showToolBar() {
        return showToolBar.get();
    }
    /** Enables or disables displaying the toolbar. */
    public DbConnectionExplorerOptions setShowToolBar(boolean value) {
        showToolBar.set(value);
        return this;
    }
}
