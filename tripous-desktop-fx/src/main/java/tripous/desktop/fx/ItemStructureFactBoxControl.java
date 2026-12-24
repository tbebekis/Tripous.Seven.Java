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

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.TitledPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import tripous.Json;
import tripous.Texts;
import tripous.data.DataModuleStructureFactBoxData;
import tripous.data.ItemFactBoxContext;
import tripous.data.ItemStructureFieldInfo;
import tripous.data.ItemStructureTableInfo;

/** Displays module metadata, its table hierarchy and all declared fields. */
public class ItemStructureFactBoxControl extends ItemFactBoxControl {
    private static final List<String> headers = List.of("Title", "Name", "Visible", "Hidden", "DataType",
            "Required", "ReadOnly", "Lookup", "Locator", "Group", "Size", "Decimals", "Default",
            "Nullable", "Width", "Expression", "SnapshotOf", "Flags");

    //  ● Formatting
    /** Displays both the visible count and the total. */
    private static String counts(int visible, int total) {
        return visible + "/" + total + " " + Texts.L("visible");
    }
    /** Marks a true flag in the field grid. */
    private static String mark(boolean value) {
        return value ? "x" : "";
    }

    //  ● Construction
    /** Creates an empty structure viewer. */
    public ItemStructureFactBoxControl() {
        getStyleClass().add("item-structure-fact-box");
    }

    //  ● Layout
    /** Creates a fresh stack for the new row, discarding the previous visual tree. */
    protected VBox createPanel() {
        var panel = new VBox(8);
        panel.setPadding(new Insets(8));
        var scroll = new ScrollPane(panel);
        scroll.setFitToWidth(true);
        setCenter(scroll);
        return panel;
    }
    /** Creates a wrapping label with optional emphasis. */
    protected Label createText(String text, boolean bold) {
        var lbl = new Label(Objects.toString(text, ""));
        lbl.setWrapText(true);
        lbl.getStyleClass().add("fact-box-text");
        if (bold) {
            lbl.setStyle("-fx-font-weight: bold;");
        }
        return lbl;
    }
    /** Aligns adjacent labels and supplies selectable read-only values. */
    protected void addRow(VBox panel, String name, Object value) {
        GridPane grid;
        if (!panel.getChildren().isEmpty() && panel.getChildren().getLast() instanceof GridPane previous
                && previous.getStyleClass().contains("fact-box-rows")) {
            grid = previous;
        } else {
            grid = new GridPane(8, 6);
            grid.getStyleClass().add("fact-box-rows");
            panel.getChildren().add(grid);
        }
        String caption = Objects.toString(name, "").stripTrailing();
        if (!caption.isEmpty() && !caption.endsWith(":")) {
            caption += ":";
        }
        var edtValue = new TextField(FactBoxText.formatValue(value));
        edtValue.setEditable(false);
        edtValue.setFocusTraversable(false);
        edtValue.setMinWidth(0);
        edtValue.setStyle("-fx-background-color: transparent; -fx-padding: 0;");
        GridPane.setHgrow(edtValue, Priority.ALWAYS);
        grid.addRow(grid.getRowCount(), createText(caption, true), edtValue);
    }
    /** Adds one field cell with a border that follows the current JavaFX theme. */
    protected void addCell(GridPane grid, int row, int column, String text, boolean header, boolean centered) {
        var lbl = createText(text, header);
        lbl.setWrapText(false);
        lbl.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        lbl.setAlignment(centered ? Pos.CENTER : Pos.CENTER_LEFT);
        lbl.setPadding(new Insets(2, 4, 2, 4));
        lbl.setStyle(lbl.getStyle() + "-fx-border-color: -fx-box-border; -fx-border-width: 0 1 1 0;");
        grid.add(lbl, column, row);
    }
    /** Projects field metadata in the same order as the desktop field headers. */
    protected void addFieldRow(GridPane grid, int row, ItemStructureFieldInfo field) {
        String[] values = {
            field.title(), field.name(), mark(field.isVisible()), mark(!field.isVisible()), field.dataType(),
            mark(field.isRequired()), mark(field.isReadOnly()), field.lookupSource(), field.locator(), field.group(),
            field.maxLength() > 0 ? Integer.toString(field.maxLength()) : "",
            field.decimals() >= 0 ? Integer.toString(field.decimals()) : "", field.defaultValue(),
            mark(field.isNullable()), field.displayWidth() > 0 ? Integer.toString(field.displayWidth()) : "",
            field.expression(), field.snapshotOf(), field.flags()
        };
        for (int i = 0; i < values.length; i++) {
            boolean centered = i == 2 || i == 3 || i == 5 || i == 6 || i == 13;
            addCell(grid, row, i, values[i], false, centered);
        }
    }
    /** Keeps wide field metadata horizontally scrollable within the pane. */
    protected Node createFieldsGrid(List<ItemStructureFieldInfo> fields) {
        var grid = new GridPane();
        grid.getStyleClass().add("fact-box-fields");
        for (int i = 0; i < headers.size(); i++) {
            addCell(grid, 0, i, Texts.L(headers.get(i), headers.get(i)), true, false);
        }
        for (int i = 0; i < fields.size(); i++) {
            addFieldRow(grid, i + 1, fields.get(i));
        }
        var scroll = new ScrollPane(grid);
        scroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setMinWidth(0);
        return scroll;
    }

    //  ● Table hierarchy
    /** Shows relation metadata and the field list for one table. */
    protected VBox createTableInfoPanel(ItemStructureTableInfo table) {
        var panel = new VBox(6);
        addRow(panel, Texts.L("Alias"), table.alias());
        addRow(panel, Texts.L("Master"), table.masterName());
        addRow(panel, Texts.L("Details"), String.join(", ", table.detailNames()));
        addRow(panel, Texts.L("KeyField", "KeyField"), table.keyField());
        if (table.isDetail()) {
            addRow(panel, Texts.L("MasterField", "MasterField"), table.masterField());
            addRow(panel, Texts.L("DetailField", "DetailField"), table.detailField());
        }
        addRow(panel, Texts.L("OneToOne", "OneToOne"), table.isOneToOne());
        addRow(panel, Texts.L("Joins"), table.joinCount());
        addRow(panel, Texts.L("Fields"), counts(table.visibleFieldCount(), table.fieldCount()));
        if (!table.fields().isEmpty()) {
            panel.getChildren().add(createFieldsGrid(table.fields()));
        }
        return panel;
    }
    /** Creates a table section indented according to its depth. */
    protected TitledPane createTableExpander(ItemStructureTableInfo table, int level, boolean expanded) {
        String header = Objects.toString(table.title(), "") + " (" + Objects.toString(table.name(), "") + ") - "
                + Texts.L(table.isUiVisible() ? "visible" : "hidden") + ", "
                + Texts.L(table.isDetail() ? "detail" : "top") + ", " + Texts.L("fields") + " "
                + table.visibleFieldCount() + "/" + table.fieldCount();
        var section = new TitledPane(header, createTableInfoPanel(table));
        section.setAnimated(false);
        section.setExpanded(expanded);
        section.setWrapText(true);
        VBox.setMargin(section, new Insets(4, 0, 0, 16 * level));
        return section;
    }
    /** Visits every detail, including tables hidden from the normal item editor. */
    protected void addTableExpanders(VBox panel, ItemStructureTableInfo table, int level, boolean expandTop) {
        panel.getChildren().add(createTableExpander(table, level, level == 0 && expandTop));
        for (var detail : table.details()) {
            addTableExpanders(panel, detail, level + 1, expandTop);
        }
    }
    /** Shows the metadata shared by the standalone structure and combined Info views. */
    protected void addStructureInfo(VBox panel, DataModuleStructureFactBoxData structure) {
        addRow(panel, Texts.L("Group"), structure.moduleGroup());
        addRow(panel, Texts.L("Module Class"), structure.moduleClassName());
        addRow(panel, Texts.L("Tables"), counts(structure.visibleTableCount(), structure.tableCount()));
        addRow(panel, Texts.L("Stocks"), structure.stockCount());
        if (structure.table() != null) {
            addTableExpanders(panel, structure.table(), 0, true);
        }
    }

    //  ● Binding
    /** Converts decoded remote structure data to the existing data module contract. */
    @Override
    public void bindRemoteFactBox(ItemFactBoxContext context, Object data) {
        bindFactBox(context, data == null || data instanceof DataModuleStructureFactBoxData ? data
                : Json.deserialize(Json.serialize(data), DataModuleStructureFactBoxData.class));
    }
    /** Replaces all displayed module information, including when a row is cleared. */
    @Override
    public void bindFactBox(ItemFactBoxContext context, Object data) {
        super.bindFactBox(context, data);
        render(createPanel(), data);
    }
    /** Renders the standalone module title and its structure. */
    protected void render(VBox panel, Object data) {
        if (data instanceof DataModuleStructureFactBoxData structure) {
            addRow(panel, Texts.L("Module"), Objects.toString(structure.moduleTitle(), "") + " ("
                    + Objects.toString(structure.moduleName(), "") + ")");
            addStructureInfo(panel, structure);
        }
    }
}
