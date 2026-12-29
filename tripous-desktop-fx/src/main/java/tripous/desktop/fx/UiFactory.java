/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.NoSuchElementException;

import javafx.beans.binding.Bindings;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TitledPane;
import javafx.scene.control.Tooltip;
import javafx.scene.image.ImageView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.TextAlignment;
import tripous.Strings;
import tripous.Texts;
import tripous.data.DataColumn;
import tripous.data.FieldDef;

/** Creates layout nodes and specialized field controls for item pages. */
public final class UiFactory {
    //  ● Columns
    /** Resolves the actual work column before creating a binding. */
    static DataColumn<?> getColumn(FieldDef field, ItemBinder binder) {
        var col = binder.dataSource().table().findColumn(field.name());
        if (col == null) {
            throw new NoSuchElementException("Missing item column: " + field.name());
        }
        return col;
    }
    /** Narrows the generic column only after checking its declared value class. */
    @SuppressWarnings("unchecked")
    static <T> DataColumn<T> typed(DataColumn<?> col, Class<T> type) {
        if (col.type() != type) {
            throw new IllegalArgumentException("Expected " + type.getSimpleName() + " for " + col.name());
        }
        return (DataColumn<T>) col;
    }

    //  ● Construction
    /** Prevents construction of this utility class. */
    private UiFactory() {
    }

    //  ● Layout
    /** Appends to a panel or assigns the content of a single-child container. */
    public static void addChild(Node parent, Node child) {
        switch (parent) {
            case ScrollPane scroll -> scroll.setContent(child);
            case TitledPane group -> group.setContent(child);
            case BorderPane border -> border.setCenter(child);
            case Pane panel -> panel.getChildren().add(child);
            default -> throw new IllegalArgumentException("Invalid layout parent.");
        }
    }
    /** Creates a vertically scrolling, width-tracking item container. */
    public static ScrollPane createScrollViewer() {
        var scroll = new ScrollPane() {
            /** Measure responsive field groups at the available width. */
            @Override
            public Orientation getContentBias() {
                if (isFitToWidth() && getContent() != null && getContent().getContentBias() == Orientation.HORIZONTAL)
                    return Orientation.HORIZONTAL;
                return super.getContentBias();
            }
        };
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        return scroll;
    }
    /** Creates a vertical stack that stretches its children. */
    public static VBox createStackPanel() {
        return new VBox();
    }
    /** Creates a horizontal strip for detail commands. */
    public static HBox createToolBarPanel() {
        var panel = new HBox();
        panel.setAlignment(Pos.CENTER_LEFT);
        panel.setPrefHeight(32);
        panel.getStyleClass().add("tool-bar");
        return panel;
    }
    /** Creates the frame around a command strip. */
    public static BorderPane createToolBarBorder() {
        var border = new BorderPane();
        border.getStyleClass().add("toolbar-container");
        return border;
    }
    /** Adds an initially expanded field group to the supplied parent. */
    public static TitledPane createExpander(Node parent, String caption) {
        var group = createExpander(caption);
        addChild(parent, group);
        return group;
    }
    /** Prepares an unattached group for a layout assembled in one operation. */
    static TitledPane createExpander(String caption) {
        var group = new TitledPane();
        group.setMinWidth(0);
        group.setText(caption);
        group.setMaxWidth(Double.MAX_VALUE);
        VBox.setMargin(group, new Insets(0, 0, 8, 0));
        return group;
    }
    /** Creates permanent item tabs. */
    public static TabPane createTabControl() {
        var tabs = new TabPane();
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        VBox.setMargin(tabs, new Insets(8, 0, 0, 0));
        return tabs;
    }

    //  ● Fields
    /** Formats a localized field caption, dropping the lookup key suffix before marking required fields. */
    public static Label createFieldLabel(FieldDef field) {
        String title = field.title();
        if (field.isLookup() && Strings.endsWithText(title, " Id")) {
            title = title.substring(0, title.length() - 3);
        }
        boolean required = field.isRequired() && !field.isBoolean();
        var lbl = new Label(required ? title + "\u00A0*" : title);
        lbl.setAlignment(Pos.CENTER_RIGHT);
        lbl.setTextAlignment(TextAlignment.RIGHT);
        lbl.setWrapText(true);
        lbl.setMaxWidth(Double.MAX_VALUE);
        if (required) {
            lbl.setStyle("-fx-font-weight: bold;");
        }
        // FieldDef uses the technical field name when no hint was supplied.
        String hint = field.toolTip();
        if (Strings.trim(hint).isEmpty() || hint.equals(field.name())) {
            hint = title;
        }
        if (!Strings.trim(hint).isEmpty()) {
            lbl.setTooltip(new Tooltip(hint));
        }
        return lbl;
    }
    /** Binds a large, unwrapped multiline editor with a fixed-width font. */
    public static TextArea createLargeMemoEditor(FieldDef field, ItemBinder binder) {
        var edt = new TextArea();
        edt.setStyle("-fx-font-family: monospace;");
        edt.setMinHeight(280);
        edt.setMaxHeight(500);
        VBox.setMargin(edt, new Insets(8, 0, 8, 0));
        binder.bind(edt, typed(getColumn(field, binder), String.class), field);
        return edt;
    }
    /** Displays the current image or a localized placeholder when the image cannot be loaded. */
    public static VBox createImageControl(FieldDef field, ItemBinder binder) {
        var view = new ImageView();
        var lblEmpty = new Label(Texts.L("No Image"));
        lblEmpty.visibleProperty().bind(view.imageProperty().isNull());
        var frame = new StackPane(view, lblEmpty);
        frame.setStyle("-fx-border-color: -fx-box-border;");
        int height = Ui.settings().formImageHeight();
        frame.setMinSize(0, height);
        frame.setPrefSize(0, height);
        frame.setMaxHeight(height);
        var clip = new Rectangle();
        clip.widthProperty().bind(frame.widthProperty());
        clip.heightProperty().bind(frame.heightProperty());
        frame.setClip(clip);
        var stretch = Ui.settings().formImageStretch();
        view.setPreserveRatio(stretch != ImageStretch.Fill);
        if (stretch == ImageStretch.UniformToFill) {
            view.fitWidthProperty().bind(Bindings.createDoubleBinding(() -> {
                var image = view.getImage();
                return image == null ? 0 : Math.max(frame.getWidth(), height * image.getWidth() / image.getHeight());
            }, frame.widthProperty(), view.imageProperty()));
        } else if (stretch != ImageStretch.None) {
            view.fitWidthProperty().bind(Bindings.max(1, frame.widthProperty().subtract(10)));
            view.setFitHeight(height - 10);
        }
        binder.bindImage(view, getColumn(field, binder), field);
        return new VBox(4, new Label(field.title()), frame);
    }
}
