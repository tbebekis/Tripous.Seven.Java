/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TitledPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import tripous.Strings;
import tripous.Texts;
import tripous.TypeStore;
import tripous.data.ConfigPropertyDef;
import tripous.data.ConfigValueKind;
import tripous.data.LookupItem;

/** Owns the controls and original editor values for one loaded settings scope. */
final class ConfigSettingsPane extends TabPane {
    /** Resolved data for one editor, prepared before constructing JavaFX controls. */
    record Setting(ConfigPropertyDef definition, String value, List<LookupItem> choices) {
    }

    private final Map<ConfigPropertyDef, Supplier<String>> readers = new LinkedHashMap<>();
    private final Map<ConfigPropertyDef, String> initial = new LinkedHashMap<>();

    //  ● Editor construction
    /** Displays a translated caption with the property name as fallback. */
    static String title(ConfigPropertyDef def) {
        return def.isTitleKeyEmpty() ? def.name() : def.title();
    }
    /** Registers the editor and its original representation after loading. */
    private void register(ConfigPropertyDef def, Node node, Supplier<String> read) {
        if (node.getId() == null) {
            node.setId(def.name());
        }
        if (node.getAccessibleText() == null) {
            node.setAccessibleText(title(def));
        }
        readers.put(def, read);
        initial.put(def, comparableValue(def, read.get()));
    }
    /** Compares the stored form of numeric drafts while allowing incomplete edits until OK. */
    private static String comparableValue(ConfigPropertyDef def, String value) {
        try {
            return validate(def, value);
        } catch (IllegalArgumentException incomplete) {
            return value;
        }
    }
    /** Creates the appropriate scalar control without starting database work. */
    private Node scalar(Setting setting) {
        var def = setting.definition();
        String value = Objects.requireNonNullElse(setting.value(), "");
        if (Ui.THEME.equals(def.name())) {
            var cboTheme = new ComboBox<String>();
            cboTheme.getItems().setAll(Ui.supportedThemes());
            cboTheme.getSelectionModel().selectFirst();
            String theme = Ui.normalizeThemeName(value);
            if (cboTheme.getItems().contains(theme)) {
                cboTheme.setValue(theme);
            }
            register(def, cboTheme, cboTheme::getValue);
            return cboTheme;
        }
        if (def.kind() == ConfigValueKind.Boolean) {
            var chValue = new CheckBox();
            String text = Strings.trim(value);
            if (!text.isEmpty() && !"true".equalsIgnoreCase(text) && !"false".equalsIgnoreCase(text)) {
                throw new IllegalArgumentException(title(def) + " " + Texts.L("requires a Boolean value."));
            }
            chValue.setSelected(Boolean.parseBoolean(text));
            register(def, chValue, () -> Boolean.toString(chValue.isSelected()));
            return chValue;
        }
        if (def.kind() == ConfigValueKind.Lookup) {
            var cboLookup = new ComboBox<LookupItem>();
            cboLookup.getItems().setAll(setting.choices());
            for (var item : setting.choices()) {
                if (Objects.toString(item.value(), "").equals(value)) {
                    cboLookup.setValue(item);
                    break;
                }
            }
            register(def, cboLookup, () -> cboLookup.getValue() == null ? ""
                    : Objects.toString(cboLookup.getValue().value(), ""));
            return cboLookup;
        }
        if (def.kind() == ConfigValueKind.Memo) {
            var edtMemo = new TextArea(value);
            edtMemo.setPrefRowCount(5);
            edtMemo.setWrapText(true);
            register(def, edtMemo, edtMemo::getText);
            return edtMemo;
        }
        var edtValue = new TextField(value);
        register(def, edtValue, edtValue::getText);
        return edtValue;
    }
    /** Adds a custom object editor or a read-only representation when none is registered. */
    private void addObject(Setting setting) {
        var def = setting.definition();
        Node content;
        if (Strings.trim(def.editorClassName()).isEmpty()) {
            var edtObject = new TextArea(setting.value());
            edtObject.setEditable(false);
            edtObject.setId(def.name());
            content = edtObject;
        } else {
            var editor = TypeStore.createInstance(def.editorClassName(), IConfigEditor.class);
            if (!(editor instanceof Node node)) {
                throw new IllegalStateException("Configuration editor must be a JavaFX node: " + def.editorClassName());
            }
            editor.loadValue(def, setting.value());
            register(def, node, editor::saveValue);
            content = node;
        }
        getTabs().add(new Tab(title(def), content));
    }
    /** Adds a caption and editor to the next grid row. */
    private void addScalar(GridPane rows, Setting setting) {
        var def = setting.definition();
        var lbl = new Label(title(def));
        lbl.setWrapText(true);
        lbl.setPrefWidth(300);
        lbl.setTooltip(new Tooltip(def.name()));
        var control = scalar(setting);
        lbl.setLabelFor(control);
        GridPane.setHgrow(control, Priority.ALWAYS);
        rows.addRow(rows.getRowCount(), lbl, control);
    }
    /** Validates numeric drafts at save time so incomplete input can still be discarded. */
    private static String validate(ConfigPropertyDef def, String value) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        if (def.kind() == ConfigValueKind.Object || def.kind() == ConfigValueKind.Memo) {
            return value;
        }
        if (value.length() > 512) {
            throw new IllegalArgumentException(title(def) + " " + Texts.L("cannot exceed 512 characters."));
        }
        try {
            return switch (def.kind()) {
                case Integer -> {
                    var number = new BigDecimal(Strings.trim(value)).stripTrailingZeros();
                    if (number.scale() > 0 || (long) number.precision() - number.scale()
                            + (number.signum() < 0 ? 1 : 0) > 512) {
                        throw new ArithmeticException("Invalid integer");
                    }
                    yield number.toPlainString();
                }
                case Double, Decimal -> new BigDecimal(Strings.trim(value)).toString();
                default -> value;
            };
        } catch (NumberFormatException | ArithmeticException invalid) {
            throw new IllegalArgumentException(title(def) + " " + Texts.L("has an invalid numeric value."), invalid);
        }
    }

    //  ● Construction
    /** Builds a complete replacement pane before the previous scope is released. */
    ConfigSettingsPane(List<Setting> settings) {
        setTabClosingPolicy(TabClosingPolicy.UNAVAILABLE);
        var groups = new VBox(8);
        groups.setPadding(new Insets(10));
        var scroll = new ScrollPane(groups);
        scroll.setFitToWidth(true);
        getTabs().add(new Tab(Texts.L("Settings"), scroll));
        var sections = new LinkedHashMap<String, GridPane>();
        for (var setting : settings) {
            var def = setting.definition();
            if (def.kind() == ConfigValueKind.Object) {
                addObject(setting);
                continue;
            }
            String group = Strings.trim(def.groupName());
            var rows = sections.computeIfAbsent(group, name -> {
                var panel = new GridPane(8, 8);
                groups.getChildren().add(new TitledPane(Texts.L(name.isEmpty() ? "General" : name), panel));
                return panel;
            });
            addScalar(rows, setting);
        }
    }

    //  ● Values
    /** Checks both scalar controls and custom editors without writing any values. */
    boolean hasChanges() {
        for (var entry : readers.entrySet()) {
            var def = entry.getKey();
            if (!Objects.equals(initial.get(def), comparableValue(def, entry.getValue().get()))) {
                return true;
            }
        }
        return false;
    }
    /** Captures local settings or just the changed editor representations for a JSON submission. */
    Map<ConfigPropertyDef, String> values(boolean changedOnly) {
        var values = new LinkedHashMap<ConfigPropertyDef, String>();
        readers.forEach((def, read) -> {
            String value = read.get();
            if (changedOnly && Objects.equals(initial.get(def), value)) {
                return;
            }
            String validated = validate(def, value);
            if (!changedOnly || !Objects.equals(initial.get(def), validated)) {
                values.put(def, validated);
            }
        });
        return values;
    }
}
