/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.List;
import java.util.Objects;

import javafx.css.CssMetaData;
import javafx.css.SimpleStyleableObjectProperty;
import javafx.css.Styleable;
import javafx.css.StyleablePropertyFactory;
import javafx.scene.paint.Color;
import jfx.incubator.scene.control.richtext.CodeArea;

/** Keeps the incubating editor and its palette integration inside the desktop module. */
final class DesktopCodeArea extends CodeArea {
    private static final StyleablePropertyFactory<DesktopCodeArea> styles =
            new StyleablePropertyFactory<>(CodeArea.getClassCssMetaData());
    private static final CssMetaData<DesktopCodeArea, Color> textColor =
            styles.createColorCssMetaData("-tp-code-text", editor -> editor.foreground, Color.BLACK);

    private final SimpleStyleableObjectProperty<Color> foreground =
            new SimpleStyleableObjectProperty<>(textColor, this, "foreground", Color.BLACK);
    private HighlightMode mode;

    //  ● Decoration
    /** Replaces only the visual rules, preserving selection, caret and undo history. */
    private void refresh() {
        setSyntaxDecorator(new CodeDecorator(mode, foreground.get()));
    }

    //  ● Construction
    /** Uses native line numbers and follows changes to the scene palette. */
    DesktopCodeArea(HighlightMode mode) {
        setLineNumbersEnabled(true);
        setWrapText(false);
        setStyle("-fx-font-family: Monospaced;");
        foreground.addListener((source, previous, current) -> refresh());
        setMode(mode);
    }

    //  ● Properties
    /** Includes the foreground color supplied by Tripous themes. */
    @Override
    public List<CssMetaData<? extends Styleable, ?>> getControlCssMetaData() {
        return styles.getCssMetaData();
    }
    /** Returns the requested mode even when its rendering falls back to plain text. */
    HighlightMode mode() {
        return mode;
    }
    /** Switches syntax rules without replacing the document. */
    void setMode(HighlightMode value) {
        if (mode != value) {
            mode = Objects.requireNonNull(value, "mode");
            refresh();
        }
    }
}
