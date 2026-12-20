/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous;

import java.io.IOException;
import java.nio.file.Path;

/** Observable application display formats stored in the shared Tripous file format. */
public final class SysGlobalSettings extends PropertyChangedSupport {
    private static final String defaultNumericFormat = "N2";
    private volatile String numericFormat = defaultNumericFormat;
    private static final String defaultDateTimeFormat = "yyyy-MM-dd HH:mm";
    private volatile String dateTimeFormat = defaultDateTimeFormat;
    private static final String defaultDateFormat = "yyyy-MM-dd";
    private volatile String dateFormat = defaultDateFormat;

    //  ● Construction
    /** Creates the shared instance owned by Sys. */
    SysGlobalSettings() {
    }

    //  ● Files
    /** Saves the settings in the configured application folder. */
    public void save() throws IOException {
        save(Sys.getAppFilePath(Sys.sysGlobalSettingsFileName()));
    }
    /** Loads the configured file if present, retaining existing subscriptions. */
    public void load() throws IOException {
        load(Sys.getAppFilePath(Sys.sysGlobalSettingsFileName()));
    }
    /** Saves the current formats as UTF-8 JSON. */
    public void save(Path filePath) throws IOException {
        Json.saveToFile(this, filePath);
    }
    /** Restores omitted formats to their defaults when loading an existing file. */
    public void load(Path filePath) throws IOException {
        Json.loadFromFile(this, filePath);
    }

    //  ● Properties
    /** Returns the display format for numbers. */
    public String numericFormat() {
        return numericFormat;
    }
    /** Sets the format for numbers. Null or blank input restores N2. */
    public void setNumericFormat(String value) {
        String effective = value == null || value.isBlank() ? defaultNumericFormat : value;
        synchronized (this) {
            if (numericFormat.equals(effective)) {
                return;
            }
            numericFormat = effective;
        }
        notifyPropertyChanged("numericFormat");
    }
    /** Returns the display format for dates with a time of day. */
    public String dateTimeFormat() {
        return dateTimeFormat;
    }
    /** Sets the format for dates with a time of day. Null or blank input restores yyyy-MM-dd HH:mm. */
    public void setDateTimeFormat(String value) {
        String effective = value == null || value.isBlank() ? defaultDateTimeFormat : value;
        synchronized (this) {
            if (dateTimeFormat.equals(effective)) {
                return;
            }
            dateTimeFormat = effective;
        }
        notifyPropertyChanged("dateTimeFormat");
    }
    /** Returns the display format for dates. */
    public String dateFormat() {
        return dateFormat;
    }
    /** Sets the format for dates. Null or blank input restores yyyy-MM-dd. */
    public void setDateFormat(String value) {
        String effective = value == null || value.isBlank() ? defaultDateFormat : value;
        synchronized (this) {
            if (dateFormat.equals(effective)) {
                return;
            }
            dateFormat = effective;
        }
        notifyPropertyChanged("dateFormat");
    }
}
