/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import javafx.application.ColorScheme;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.scene.Scene;
import javafx.scene.control.ComboBox;
import javafx.stage.Window;
import tripous.UserContext;

/** Manages Tripous CSS on the JavaFX application thread without retaining closed windows. */
final class UiThemes {
    private static final String common = resource("controls");
    private static final Map<String, String> palettes = Ui.standardThemes().stream()
            .filter(name -> !name.equals(Ui.DEFAULT_THEME))
            .collect(Collectors.toUnmodifiableMap(name -> name, name -> resource(name.toLowerCase(Locale.ROOT))));
    private static final ChangeListener<Scene> sceneListener = (source, previous, scene) -> style(scene);
    private static final Object selectorKey = new Object();
    private static String requested;
    private static String palette;

    //  ● Stylesheets
    /** Resolves CSS from the desktop module, including when loaded from a JAR. */
    private static String resource(String name) {
        String path = "themes/" + name + ".css";
        return Objects.requireNonNull(UiThemes.class.getResource(path), path).toExternalForm();
    }
    /** Maps Default to the current system preference. */
    private static String resolvePalette() {
        for (var entry : palettes.entrySet()) {
            if (entry.getKey().equalsIgnoreCase(requested)) {
                return entry.getValue();
            }
        }
        return palettes.get(Platform.getPreferences().getColorScheme() == ColorScheme.DARK
                ? Ui.DARK_THEME : Ui.LIGHT_THEME);
    }
    /** Keeps application styles after the shared rules so local overrides keep their precedence. */
    private static void style(Scene scene) {
        if (scene == null) {
            return;
        }
        var sheets = scene.getStylesheets();
        if (sheets.size() >= 2 && palettes.containsValue(sheets.get(0)) && common.equals(sheets.get(1))) {
            if (!palette.equals(sheets.getFirst())) {
                sheets.set(0, palette);
            }
            return;
        }
        sheets.removeIf(url -> url.equals(common) || palettes.containsValue(url));
        sheets.addAll(0, List.of(palette, common));
    }
    /** Observes scene replacement only for the lifetime of a visible window. */
    private static void attach(Window window) {
        window.sceneProperty().addListener(sceneListener);
        style(window.getScene());
    }
    /** Installs one application-wide listener for windows and one for system appearance. */
    private static void observe() {
        Window.getWindows().addListener((ListChangeListener<Window>) change -> {
            while (change.next()) {
                for (var window : change.getRemoved()) {
                    window.sceneProperty().removeListener(sceneListener);
                }
                for (var window : change.getAddedSubList()) {
                    attach(window);
                }
            }
        });
        Platform.getPreferences().colorSchemeProperty().addListener((source, previous, next) -> {
            if (Ui.DEFAULT_THEME.equalsIgnoreCase(requested)) {
                apply(requested);
            }
        });
        Window.getWindows().forEach(UiThemes::attach);
    }

    //  ● Construction
    /** Prevents instantiation. */
    private UiThemes() {
    }

    //  ● Application
    /** Updates all visible scenes, including dialogs and popup controls. */
    static void apply(String name) {
        boolean first = requested == null;
        requested = name;
        palette = resolvePalette();
        JavaFxAssets.applyPalette(!palette.equals(palettes.get(Ui.LIGHT_THEME)));
        if (first) {
            observe();
        } else {
            Window.getWindows().forEach(window -> style(window.getScene()));
        }
    }
    /** Replaces an earlier binding without writing during initialization or retaining its user. */
    static void initializeSelector(ComboBox<String> selector, UserContext context, String theme) {
        if (selector.getProperties().remove(selectorKey) instanceof Runnable detach) {
            detach.run();
        }
        selector.setItems(FXCollections.observableArrayList(Ui.standardThemes()));
        selector.setValue(theme);
        Ui.applyTheme(theme);
        ChangeListener<String> listener = new ChangeListener<>() {
            //  ● Selection
            /** Restores the previous selection on failure without invoking the save handler again. */
            @Override
            public void changed(ObservableValue<? extends String> source, String old, String next) {
                if (next == null) {
                    return;
                }
                try {
                    if (!next.equals(Ui.getConfiguredTheme(context))) {
                        Ui.saveConfiguredTheme(next, context);
                    }
                } catch (SQLException | RuntimeException failure) {
                    selector.valueProperty().removeListener(this);
                    try {
                        selector.setValue(old);
                    } finally {
                        selector.valueProperty().addListener(this);
                    }
                    Ui.reportFailure(failure);
                }
            }
        };
        selector.valueProperty().addListener(listener);
        selector.getProperties().put(selectorKey, (Runnable) () -> selector.valueProperty().removeListener(listener));
    }
}
