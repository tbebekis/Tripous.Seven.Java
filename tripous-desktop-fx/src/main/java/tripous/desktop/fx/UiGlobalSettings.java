/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;

import javafx.stage.Screen;
import tripous.Json;
import tripous.PropertyChangedSupport;
import tripous.Sys;

/** Observable settings for desktop layouts, grids and notifications. */
public final class UiGlobalSettings extends PropertyChangedSupport {
    private static final String defaultNoteForeground = "#FF000000";
    private static final String defaultNoteInfoBackground = "#FFFFFFD7";
    private static final String defaultNoteSuccessBackground = "#FFE7FFFF";
    private static final String defaultNoteWarningBackground = "#FFE7FFE7";
    private static final String defaultNoteErrorBackground = "#FFFFE7E7";

    private volatile int formColumnCount;
    private volatile double formColumnWidth;
    private volatile int formMemoRowCount;
    private volatile int formMaxControlsPerColumn;
    private volatile int formImageHeight;
    private volatile ImageStretch formImageStretch = ImageStretch.Uniform;
    private volatile boolean showIdColumnsInGrids;
    private volatile double detailGridMinHeight;
    private volatile boolean showLocatorGridFilterPanel;
    private volatile boolean showDataFormLog = true;
    private volatile boolean showDataFormFactBoxPane = true;
    private volatile int noteDurationSeconds;
    private volatile double noteWidth;
    private volatile double noteHeight;
    private volatile String noteForeground = defaultNoteForeground;
    private volatile String noteInfoBackground = defaultNoteInfoBackground;
    private volatile String noteSuccessBackground = defaultNoteSuccessBackground;
    private volatile String noteWarningBackground = defaultNoteWarningBackground;
    private volatile String noteErrorBackground = defaultNoteErrorBackground;

    //  ● Layout defaults
    /** Uses the screen containing the largest portion of the main window, in JavaFX logical units. */
    private static double screenWidth() {
        var window = Ui.mainWindow();
        if (window == null || !window.isShowing()) {
            return 1024;
        }
        var x = window.getX();
        var y = window.getY();
        var width = window.getWidth();
        var height = window.getHeight();
        double result = 1024;
        double largestArea = 0;
        for (var screen : Screen.getScreensForRectangle(x, y, width, height)) {
            var bounds = screen.getBounds();
            double overlapX = Math.min(x + width, bounds.getMaxX()) - Math.max(x, bounds.getMinX());
            double overlapY = Math.min(y + height, bounds.getMaxY()) - Math.max(y, bounds.getMinY());
            double area = overlapX * overlapY;
            if (area > largestArea) {
                largestArea = area;
                result = screen.getVisualBounds().getWidth();
            }
        }
        return result;
    }
    /** Reserves the desktop sidebar width before distributing form controls. */
    private static double availableWidth() {
        return screenWidth() - 350;
    }
    /** Selects the automatic column count from the available width. */
    private static int defaultColumnCount(double width) {
        return width > 1100 ? 3 : 2;
    }
    /** Uses the automatic column count even when the configured count is explicit. */
    private static double defaultColumnWidth() {
        double width = availableWidth();
        return width / defaultColumnCount(width);
    }

    //  ● Construction
    /** Creates the shared instance owned by Ui. */
    UiGlobalSettings() {
    }

    //  ● Files
    /** Saves the effective values to the configured application file. */
    public void save() throws IOException {
        save(Sys.getAppFilePath(Ui.uiGlobalSettingsFileName()));
    }
    /** Loads the configured file if present. */
    public void load() throws IOException {
        load(Sys.getAppFilePath(Ui.uiGlobalSettingsFileName()));
    }
    /** Saves the effective settings as UTF-8 JSON. */
    public void save(Path filePath) throws IOException {
        Json.saveToFile(this, filePath);
    }
    /** Populates the existing instance and retains its subscribers. */
    public void load(Path filePath) throws IOException {
        Json.loadFromFile(this, filePath);
    }

    //  ● Form layout
    /** Returns the number of form columns. */
    public int formColumnCount() {
        int value = formColumnCount;
        return value >= 1 && value <= 3 ? value : defaultColumnCount(availableWidth());
    }
    /** Sets the number of form columns. Values outside 1 to 3 select the default. */
    public void setFormColumnCount(int value) {
        synchronized (this) {
            if (formColumnCount == value) {
                return;
            }
            formColumnCount = value;
        }
        notifyPropertyChanged("formColumnCount");
    }
    /** Returns the form column width in logical pixels. */
    public double formColumnWidth() {
        double value = formColumnWidth;
        return value >= 250 && value <= 600 ? value : defaultColumnWidth();
    }
    /** Sets the form column width in logical pixels. Values outside 250 to 600 select the default. */
    public void setFormColumnWidth(double value) {
        synchronized (this) {
            if (formColumnWidth == value) {
                return;
            }
            formColumnWidth = value;
        }
        notifyPropertyChanged("formColumnWidth");
    }
    /** Returns the number of visible memo rows. */
    public int formMemoRowCount() {
        int value = formMemoRowCount;
        return value >= 3 && value <= 5 ? value : 3;
    }
    /** Sets the number of visible memo rows. Values outside 3 to 5 select the default. */
    public void setFormMemoRowCount(int value) {
        synchronized (this) {
            if (formMemoRowCount == value) {
                return;
            }
            formMemoRowCount = value;
        }
        notifyPropertyChanged("formMemoRowCount");
    }
    /** Returns the maximum number of controls per column. */
    public int formMaxControlsPerColumn() {
        int value = formMaxControlsPerColumn;
        return value >= 4 && value <= 12 ? value : 8;
    }
    /** Sets the maximum number of controls per column. Values outside 4 to 12 select the default. */
    public void setFormMaxControlsPerColumn(int value) {
        synchronized (this) {
            if (formMaxControlsPerColumn == value) {
                return;
            }
            formMaxControlsPerColumn = value;
        }
        notifyPropertyChanged("formMaxControlsPerColumn");
    }
    /** Returns the image editor height in logical pixels. */
    public int formImageHeight() {
        int value = formImageHeight;
        return value >= 80 && value <= 300 ? value : 160;
    }
    /** Sets the image editor height in logical pixels. Values outside 80 to 300 select the default. */
    public void setFormImageHeight(int value) {
        synchronized (this) {
            if (formImageHeight == value) {
                return;
            }
            formImageHeight = value;
        }
        notifyPropertyChanged("formImageHeight");
    }
    /** Returns the image scaling mode. */
    public ImageStretch formImageStretch() {
        return formImageStretch;
    }
    /** Sets the image scaling mode. Missing JSON values map to None. */
    public void setFormImageStretch(ImageStretch value) {
        value = value == null ? ImageStretch.None : value;
        synchronized (this) {
            if (formImageStretch == value) {
                return;
            }
            formImageStretch = value;
        }
        notifyPropertyChanged("formImageStretch");
    }

    //  ● Grids and data forms
    /** Returns the visibility of identifier columns in grids. */
    public boolean showIdColumnsInGrids() {
        return showIdColumnsInGrids;
    }
    /** Sets the visibility of identifier columns in grids. */
    public void setShowIdColumnsInGrids(boolean value) {
        synchronized (this) {
            if (showIdColumnsInGrids == value) {
                return;
            }
            showIdColumnsInGrids = value;
        }
        notifyPropertyChanged("showIdColumnsInGrids");
    }
    /** Returns the minimum detail grid height in logical pixels. */
    public double detailGridMinHeight() {
        double value = detailGridMinHeight;
        return value >= 180 && value <= 350 ? value : 240;
    }
    /** Sets the minimum detail grid height in logical pixels. Values outside 180 to 350 select the default. */
    public void setDetailGridMinHeight(double value) {
        synchronized (this) {
            if (detailGridMinHeight == value) {
                return;
            }
            detailGridMinHeight = value;
        }
        notifyPropertyChanged("detailGridMinHeight");
    }
    /** Returns the visibility of the locator grid filter panel. */
    public boolean showLocatorGridFilterPanel() {
        return showLocatorGridFilterPanel;
    }
    /** Sets the visibility of the locator grid filter panel. */
    public void setShowLocatorGridFilterPanel(boolean value) {
        synchronized (this) {
            if (showLocatorGridFilterPanel == value) {
                return;
            }
            showLocatorGridFilterPanel = value;
        }
        notifyPropertyChanged("showLocatorGridFilterPanel");
    }
    /** Returns the visibility of the data form log. */
    public boolean showDataFormLog() {
        return showDataFormLog;
    }
    /** Sets the visibility of the data form log. */
    public void setShowDataFormLog(boolean value) {
        synchronized (this) {
            if (showDataFormLog == value) {
                return;
            }
            showDataFormLog = value;
        }
        notifyPropertyChanged("showDataFormLog");
    }
    /** Returns the visibility of the data form fact box pane. */
    public boolean showDataFormFactBoxPane() {
        return showDataFormFactBoxPane;
    }
    /** Sets the visibility of the data form fact box pane. */
    public void setShowDataFormFactBoxPane(boolean value) {
        synchronized (this) {
            if (showDataFormFactBoxPane == value) {
                return;
            }
            showDataFormFactBoxPane = value;
        }
        notifyPropertyChanged("showDataFormFactBoxPane");
    }

    //  ● Notifications
    /** Returns the notification duration in seconds. */
    public int noteDurationSeconds() {
        int value = noteDurationSeconds;
        return value >= 1 && value <= 30 ? value : 10;
    }
    /** Sets the notification duration in seconds. Values outside 1 to 30 select the default. */
    public void setNoteDurationSeconds(int value) {
        synchronized (this) {
            if (noteDurationSeconds == value) {
                return;
            }
            noteDurationSeconds = value;
        }
        notifyPropertyChanged("noteDurationSeconds");
    }
    /** Returns the notification width in logical pixels. */
    public double noteWidth() {
        double value = noteWidth;
        return value >= 220 && value <= 600 ? value : 350;
    }
    /** Sets the notification width in logical pixels. Values outside 220 to 600 select the default. */
    public void setNoteWidth(double value) {
        synchronized (this) {
            if (noteWidth == value) {
                return;
            }
            noteWidth = value;
        }
        notifyPropertyChanged("noteWidth");
    }
    /** Returns the notification height in logical pixels. */
    public double noteHeight() {
        double value = noteHeight;
        return value >= 70 && value <= 220 ? value : 100;
    }
    /** Sets the notification height in logical pixels. Values outside 70 to 220 select the default. */
    public void setNoteHeight(double value) {
        synchronized (this) {
            if (noteHeight == value) {
                return;
            }
            noteHeight = value;
        }
        notifyPropertyChanged("noteHeight");
    }
    /** Returns the notification text color. */
    public String noteForeground() {
        String value = noteForeground;
        return value == null || value.isBlank() ? defaultNoteForeground : value;
    }
    /** Sets the notification text color. Use #AARRGGBB. */
    public void setNoteForeground(String value) {
        synchronized (this) {
            if (Objects.equals(noteForeground, value)) {
                return;
            }
            noteForeground = value;
        }
        notifyPropertyChanged("noteForeground");
    }
    /** Returns the information background color. */
    public String noteInfoBackground() {
        String value = noteInfoBackground;
        return value == null || value.isBlank() ? defaultNoteInfoBackground : value;
    }
    /** Sets the information background color. Use #AARRGGBB. */
    public void setNoteInfoBackground(String value) {
        synchronized (this) {
            if (Objects.equals(noteInfoBackground, value)) {
                return;
            }
            noteInfoBackground = value;
        }
        notifyPropertyChanged("noteInfoBackground");
    }
    /** Returns the success background color. */
    public String noteSuccessBackground() {
        String value = noteSuccessBackground;
        return value == null || value.isBlank() ? defaultNoteSuccessBackground : value;
    }
    /** Sets the success background color. Use #AARRGGBB. */
    public void setNoteSuccessBackground(String value) {
        synchronized (this) {
            if (Objects.equals(noteSuccessBackground, value)) {
                return;
            }
            noteSuccessBackground = value;
        }
        notifyPropertyChanged("noteSuccessBackground");
    }
    /** Returns the warning background color. */
    public String noteWarningBackground() {
        String value = noteWarningBackground;
        return value == null || value.isBlank() ? defaultNoteWarningBackground : value;
    }
    /** Sets the warning background color. Use #AARRGGBB. */
    public void setNoteWarningBackground(String value) {
        synchronized (this) {
            if (Objects.equals(noteWarningBackground, value)) {
                return;
            }
            noteWarningBackground = value;
        }
        notifyPropertyChanged("noteWarningBackground");
    }
    /** Returns the error background color. */
    public String noteErrorBackground() {
        String value = noteErrorBackground;
        return value == null || value.isBlank() ? defaultNoteErrorBackground : value;
    }
    /** Sets the error background color. Use #AARRGGBB. */
    public void setNoteErrorBackground(String value) {
        synchronized (this) {
            if (Objects.equals(noteErrorBackground, value)) {
                return;
            }
            noteErrorBackground = value;
        }
        notifyPropertyChanged("noteErrorBackground");
    }
}
