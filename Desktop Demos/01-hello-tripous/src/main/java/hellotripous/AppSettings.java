/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package hellotripous;

import java.io.IOException;

import tripous.Json;
import tripous.Sys;
import tripous.desktop.fx.Ui;

/** Stores the selected theme in the demo's application folder. */
public class AppSettings {
    private String theme = Ui.DARK_THEME;

    //  ● Persistence
    /** Loads the saved preferences when the file exists. */
    public void load() throws IOException {
        Json.loadFromFile(this, Sys.getAppFilePath("AppSettings.json"));
    }
    /** Saves the preferences for the next launch. */
    public void save() throws IOException {
        Json.saveToFile(this, Sys.getAppFilePath("AppSettings.json"));
    }

    //  ● Preferences
    /** Returns the preferred theme. */
    public String theme() {
        return theme;
    }
    /** Records the selected theme. */
    public void setTheme(String value) {
        theme = value;
    }
}
