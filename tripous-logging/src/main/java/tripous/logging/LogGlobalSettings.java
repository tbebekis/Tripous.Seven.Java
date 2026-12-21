/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.logging;

import tripous.Json;
import tripous.PropertyChangedSupport;
import tripous.Sys;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Observable view of the global logger. Only effective changes made through
 * this instance notify subscribers. Direct Logger changes are visible immediately.
 */
public final class LogGlobalSettings extends PropertyChangedSupport {
    //  ● Construction
    /** Creates the shared instance owned by Logger. */
    LogGlobalSettings() {
    }

    //  ● Files
    /** Saves the settings in the configured application folder. */
    public void save() throws IOException {
        save(Sys.getAppFilePath(Logger.logGlobalSettingsFileName()));
    }
    /** Loads the configured file if present. */
    public void load() throws IOException {
        load(Sys.getAppFilePath(Logger.logGlobalSettingsFileName()));
    }
    /** Writes the effective settings as UTF-8 JSON. */
    public void save(Path filePath) throws IOException {
        Json.saveToFile(this, filePath);
    }
    /** Loads an existing file in place. Omitted Active and MinLevel become false and None. */
    public void load(Path filePath) throws IOException {
        Json.loadFromFile(this, filePath);
    }

    //  ● Properties
    /** Returns whether the logger is active. */
    public boolean active() {
        return Logger.active();
    }
    /** Suspends or resumes once when the requested state differs from the current state. */
    public void setActive(boolean value) {
        if (Logger.changeActive(value)) {
            notifyPropertyChanged("active");
        }
    }
    /** Returns the minimum accepted severity. */
    public LogLevel minLevel() {
        return Logger.minLevel();
    }
    /** Treats a missing level as the zero-valued C# level None. */
    public void setMinLevel(LogLevel value) {
        LogLevel effective = value == null ? LogLevel.None : value;
        if (minLevel() != effective) {
            Logger.setMinLevel(effective);
            notifyPropertyChanged("minLevel");
        }
    }
    /** Returns the effective folder as plain path text for the shared JSON format. */
    public String logFolderPath() {
        return Logger.resolvedLogFolderPath().toString();
    }
    /** Selects a folder. Null or blank text restores the application default. */
    public void setLogFolderPath(String value) {
        String previous = logFolderPath();
        Logger.setLogFolderPath(value == null || value.isBlank() ? null : Path.of(value));
        if (!previous.equals(logFolderPath())) {
            notifyPropertyChanged("logFolderPath");
        }
    }
    /** Returns the retention check interval in entries. */
    public int retainPolicyCounter() {
        return Logger.retainPolicyCounter();
    }
    /** Sets the retention check interval in entries using the logger's limits. */
    public void setRetainPolicyCounter(int value) {
        int previous = retainPolicyCounter();
        Logger.setRetainPolicyCounter(value);
        if (previous != retainPolicyCounter()) {
            notifyPropertyChanged("retainPolicyCounter");
        }
    }
    /** Returns the retention period in days. */
    public int retainDays() {
        return Logger.retainDays();
    }
    /** Sets the retention period in days using the logger's limits. */
    public void setRetainDays(int value) {
        int previous = retainDays();
        Logger.setRetainDays(value);
        if (previous != retainDays()) {
            notifyPropertyChanged("retainDays");
        }
    }
    /** Returns the file size threshold in kilobytes. */
    public int maxSizeKiloBytes() {
        return Logger.maxSizeKiloBytes();
    }
    /** Sets the file size threshold in kilobytes using the logger's limits. */
    public void setMaxSizeKiloBytes(int value) {
        int previous = maxSizeKiloBytes();
        Logger.setMaxSizeKiloBytes(value);
        if (previous != maxSizeKiloBytes()) {
            notifyPropertyChanged("maxSizeKiloBytes");
        }
    }
}
