/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.Json;
import tripous.PropertyChangedSupport;
import tripous.Sys;

import java.io.IOException;
import java.nio.file.Path;

/** Shared data-layer settings. Only changes to effective values notify subscribers. */
public final class DbGlobalSettings extends PropertyChangedSupport {
    private volatile int defaultRowLimit = 400;
    private volatile int defaultCommandTimeoutSeconds = 30;
    private volatile boolean idFieldsVisible = false;
    private volatile int locatorMinimumSearchTextLength = 3;
    private volatile int locatorMaximumDropDownRows = 75;
    private volatile boolean logSqlStatements = false;
    private volatile boolean logSqlParameterValues = false;

    //  ● Construction
    /** Creates the settings owned by Db. */
    DbGlobalSettings() {
    }

    //  ● Files
    /** Saves the shared data settings in the configured application folder. */
    public void save() throws IOException {
        save(Sys.getAppFilePath(Db.dbGlobalSettingsFileName()));
    }
    /** Loads the configured file if present, retaining existing subscriptions. */
    public void load() throws IOException {
        load(Sys.getAppFilePath(Db.dbGlobalSettingsFileName()));
    }
    /** Writes the current settings as UTF-8 JSON. */
    public void save(Path filePath) throws IOException {
        Json.saveToFile(this, filePath);
    }
    /** Applies settings through their setters if the file exists. */
    public void load(Path filePath) throws IOException {
        Json.loadFromFile(this, filePath);
    }

    //  ● Properties
    /** Returns the default row limit for lists. */
    public int defaultRowLimit() {
        return defaultRowLimit;
    }
    /** Sets the default row limit for lists. Invalid values restore 400. */
    public void setDefaultRowLimit(int value) {
        int effective = value > 0 ? value : 400;
        synchronized (this) {
            if (defaultRowLimit == effective) {
                return;
            }
            defaultRowLimit = effective;
        }
        notifyPropertyChanged("defaultRowLimit");
    }
    /** Returns the command timeout in seconds for new connections. */
    public int defaultCommandTimeoutSeconds() {
        return defaultCommandTimeoutSeconds;
    }
    /** Sets the command timeout in seconds for new connections. Invalid values restore 30. */
    public void setDefaultCommandTimeoutSeconds(int value) {
        int effective = value > 0 ? value : 30;
        synchronized (this) {
            if (defaultCommandTimeoutSeconds == effective) {
                return;
            }
            defaultCommandTimeoutSeconds = effective;
        }
        notifyPropertyChanged("defaultCommandTimeoutSeconds");
    }
    /** Returns whether identifier fields are visible. */
    public boolean idFieldsVisible() {
        return idFieldsVisible;
    }
    /** Sets whether identifier fields are visible. */
    public void setIdFieldsVisible(boolean value) {
        synchronized (this) {
            if (idFieldsVisible == value) {
                return;
            }
            idFieldsVisible = value;
        }
        notifyPropertyChanged("idFieldsVisible");
    }
    /** Returns the minimum search length for locators. */
    public int locatorMinimumSearchTextLength() {
        return locatorMinimumSearchTextLength;
    }
    /** Sets the minimum search length for locators. Invalid values restore 3. */
    public void setLocatorMinimumSearchTextLength(int value) {
        int effective = value >= 3 && value <= 6 ? value : 3;
        synchronized (this) {
            if (locatorMinimumSearchTextLength == effective) {
                return;
            }
            locatorMinimumSearchTextLength = effective;
        }
        notifyPropertyChanged("locatorMinimumSearchTextLength");
    }
    /** Returns the maximum number of locator drop-down rows. */
    public int locatorMaximumDropDownRows() {
        return locatorMaximumDropDownRows;
    }
    /** Sets the maximum number of locator drop-down rows. Invalid values restore 75. */
    public void setLocatorMaximumDropDownRows(int value) {
        int effective = value >= 30 && value <= 150 ? value : 75;
        synchronized (this) {
            if (locatorMaximumDropDownRows == effective) {
                return;
            }
            locatorMaximumDropDownRows = effective;
        }
        notifyPropertyChanged("locatorMaximumDropDownRows");
    }
    /** Returns whether SQL statement logging is enabled. */
    public boolean logSqlStatements() {
        return logSqlStatements;
    }
    /** Sets whether SQL statement logging is enabled. */
    public void setLogSqlStatements(boolean value) {
        synchronized (this) {
            if (logSqlStatements == value) {
                return;
            }
            logSqlStatements = value;
        }
        notifyPropertyChanged("logSqlStatements");
    }
    /** Returns whether enabled SQL logging includes potentially sensitive parameter values. */
    public boolean logSqlParameterValues() {
        return logSqlParameterValues;
    }
    /** Enables values for SQL diagnostics. UIs must restrict this setting to God and Admin. */
    public void setLogSqlParameterValues(boolean value) {
        synchronized (this) {
            if (logSqlParameterValues == value) {
                return;
            }
            logSqlParameterValues = value;
        }
        notifyPropertyChanged("logSqlParameterValues");
    }
}
