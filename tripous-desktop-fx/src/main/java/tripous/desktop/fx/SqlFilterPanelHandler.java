/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.text.DecimalFormat;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Control;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;
import tripous.Strings;
import tripous.Sys;
import tripous.data.BoolOp;
import tripous.data.ConditionOp;
import tripous.data.DataFieldType;
import tripous.data.SqlFilterDef;
import tripous.data.SqlFilterDefs;

/** Builds filter editors and collects independent search criteria on the JavaFX thread. */
public class SqlFilterPanelHandler {
    private final VBox panel;
    private final Locale locale;
    private final List<SqlFilterInfo> infos = new ArrayList<>();

    //  ● Editors
    /** Keeps integer input integral and retains full precision when displaying decimal values. */
    private DecimalFormat numberFormat(DataFieldType type) {
        var format = FieldFormats.number(type.isInteger() ? "0" : "#,##0.###", locale);
        format.setParseIntegerOnly(type.isInteger());
        format.setMaximumFractionDigits(Integer.MAX_VALUE);
        return format;
    }
    /** Reads typed dates, including partial dates, without reinterpreting a displayed two-digit year. */
    private LocalDate readDate(DatePicker picker, String text) {
        String input = Strings.trim(text);
        if (input.isEmpty()) {
            return null;
        }
        if (input.equals(picker.getConverter().toString(picker.getValue()))) {
            return picker.getValue();
        }
        return DateInput.parse(input, locale);
    }
    /** Uses date-only selection for both date and timestamp filters. */
    private DatePicker createDatePicker(Object value) {
        var picker = new DatePicker();
        var format = DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(locale);
        picker.setConverter(new StringConverter<>() {
            /** Formats the calendar value for the application locale. */
            @Override
            public String toString(LocalDate date) {
                return date == null ? "" : format.format(date);
            }
            /** Keeps an invalid draft available for validation during collection. */
            @Override
            public LocalDate fromString(String text) {
                try {
                    return readDate(picker, text);
                } catch (DateTimeParseException failure) {
                    if (!picker.isFocused()) {
                        return picker.getValue();
                    }
                    throw failure;
                }
            }
        });
        picker.valueProperty().addListener((source, previous, current) -> picker.cancelEdit());
        if (value instanceof LocalDate date) {
            picker.setValue(date);
        } else if (value instanceof LocalDateTime stamp) {
            picker.setValue(stamp.toLocalDate());
        }
        picker.setMaxWidth(Double.MAX_VALUE);
        return picker;
    }
    /** Creates a text or calendar editor with the initial filter value. */
    private Control createValueControl(DataFieldType type, Object value) {
        if (type.isDateTime()) {
            return createDatePicker(value);
        }
        var edtValue = new TextField();
        if (value != null) {
            edtValue.setText(type.isNumeric() && value instanceof Number
                    ? numberFormat(type).format(value) : value.toString());
        }
        return edtValue;
    }
    /** Offers a string range only when the definition explicitly requests one. */
    private static ComboBox<ConditionOp> createConditionCombo(SqlFilterDef filter) {
        var cboCondition = new ComboBox<ConditionOp>();
        var operations = cboCondition.getItems();
        if (filter.filterDataType() == DataFieldType.String) {
            operations.addAll(ConditionOp.Equal, ConditionOp.Contains, ConditionOp.StartsWith, ConditionOp.EndsWith);
            if (filter.conditionOp() == ConditionOp.Between) {
                operations.add(ConditionOp.Between);
            }
        } else {
            operations.addAll(ConditionOp.Equal, ConditionOp.GreaterOrEqual, ConditionOp.LessOrEqual, ConditionOp.Between);
        }
        cboCondition.setValue(operations.contains(filter.conditionOp()) ? filter.conditionOp() : ConditionOp.Equal);
        return cboCondition;
    }
    /** Keeps hidden controls out of the layout. */
    private static void show(Control control, boolean visible) {
        control.setManaged(visible);
        control.setVisible(visible);
    }
    /** Builds a header and connects the second editor to the selected condition. */
    private static VBox createRow(SqlFilterInfo info) {
        var filter = info.filterDef();
        var cboBool = new ComboBox<BoolOp>();
        cboBool.getItems().addAll(BoolOp.And, BoolOp.Or);
        cboBool.setValue(filter.boolOp() == BoolOp.Or ? BoolOp.Or : BoolOp.And);
        var cboCondition = createConditionCombo(filter);
        info.setBoolOpCombo(cboBool);
        info.setConditionOpCombo(cboCondition);
        cboBool.setUserData(info);
        cboCondition.setUserData(info);
        boolean flag = filter.filterDataType() == DataFieldType.Boolean;
        show(cboCondition, !flag);
        show(info.control2(), !flag && cboCondition.getValue() == ConditionOp.Between);
        cboCondition.valueProperty().addListener((source, previous, current) ->
                show(info.control2(), !flag && current == ConditionOp.Between));

        var header = new GridPane(6, 0);
        var title = new ColumnConstraints();
        title.setHgrow(Priority.ALWAYS);
        title.setMinWidth(0);
        header.getColumnConstraints().addAll(new ColumnConstraints(), title, new ColumnConstraints());
        var lblTitle = new Label(filter.title());
        lblTitle.setLabelFor(info.control());
        header.setAlignment(Pos.CENTER_LEFT);
        header.addRow(0, cboBool, lblTitle, cboCondition);
        var row = new VBox(4, header, info.control(), info.control2());
        row.getStyleClass().add("sql-filter");
        return row;
    }

    //  ● Values
    /** Maps All to null and converts the other choices to canonical integer values. */
    private Object readValue(Control control, DataFieldType type) {
        if (control instanceof ComboBox<?> cbo && type == DataFieldType.Boolean) {
            return switch (cbo.getSelectionModel().getSelectedIndex()) {
                case 1 -> 1;
                case 2 -> 0;
                default -> null;
            };
        }
        if (control instanceof DatePicker picker) {
            var date = readDate(picker, picker.getEditor().getText());
            return date != null && type == DataFieldType.DateTime ? date.atStartOfDay() : date;
        }
        if (control instanceof TextField edt) {
            String text = edt.getText();
            String input = Strings.trim(text);
            if (input.isEmpty()) {
                return null;
            }
            if (type.isNumeric()) {
                if (input.startsWith("+") && input.length() > 1 && Character.isDigit(input.charAt(1))) {
                    input = input.substring(1);
                }
                return FieldFormats.parseNumber(input, type.getJavaType(), numberFormat(type));
            }
            return text;
        }
        return null;
    }
    /** Clears pending typed text as well as a selected date. */
    private static void clearValue(Control control) {
        if (control instanceof TextField edt) {
            edt.clear();
        } else if (control instanceof DatePicker picker) {
            picker.setValue(null);
            picker.getEditor().clear();
        }
    }

    //  ● Construction
    /** Uses the application's current formatting locale. */
    public SqlFilterPanelHandler(VBox panel) {
        this.panel = Objects.requireNonNull(panel, "panel");
        locale = Locale.getDefault(Locale.Category.FORMAT);
    }

    //  ● Filter controls
    /** Creates the value editors before the panel adds its operators and title. */
    protected SqlFilterInfo createFilterInfo(SqlFilterDef filterDef) {
        var info = new SqlFilterInfo();
        info.setFilterDef(filterDef);
        var type = filterDef.filterDataType();
        if (type == DataFieldType.Boolean) {
            var cboValue = new ComboBox<String>();
            cboValue.getItems().addAll("All", "True", "False");
            cboValue.setMaxWidth(Double.MAX_VALUE);
            int index = 0;
            if (filterDef.conditionOp() == ConditionOp.Equal && filterDef.value() != null) {
                index = Sys.toBoolean(filterDef.value()) ? 1 : 2;
            }
            cboValue.getSelectionModel().select(index);
            info.setBooleanValueCombo(cboValue);
            info.setControl(cboValue);
        } else {
            info.setControl(createValueControl(type, filterDef.value()));
        }
        info.setControl2(createValueControl(type, filterDef.value2()));
        return info;
    }
    /** Replaces the panel contents. A null list removes all filters. */
    public void createFilterControls(SqlFilterDefs filterDefs) {
        infos.clear();
        panel.getChildren().clear();
        if (filterDefs != null) {
            for (var filter : filterDefs) {
                var info = createFilterInfo(filter);
                var row = createRow(info);
                VBox.setMargin(row, new Insets(0, 0, 8, 0));
                panel.getChildren().add(row);
                infos.add(info);
            }
        }
    }
    /** Returns a live, read-only view of the editors in panel order. */
    public List<SqlFilterInfo> filterInfos() {
        return Collections.unmodifiableList(infos);
    }

    //  ● Search criteria
    /** Collects complete conditions without parsing hidden bounds or changing the source definitions. */
    public SqlFilterDefs collectValues() {
        var result = new SqlFilterDefs();
        result.setAllowDuplicateNames(true);
        for (var info : infos) {
            var source = info.filterDef();
            var type = source.filterDataType();
            var condition = type == DataFieldType.Boolean ? ConditionOp.Equal
                    : Objects.requireNonNullElse(info.conditionOpCombo().getValue(), source.conditionOp());
            Object value = readValue(info.control(), type);
            Object value2 = condition == ConditionOp.Between ? readValue(info.control2(), type) : null;
            if (value == null || condition == ConditionOp.Between && value2 == null) {
                continue;
            }
            var filter = (SqlFilterDef) source.clone();
            filter.setBoolOp(Objects.requireNonNullElse(info.boolOpCombo().getValue(), source.boolOp()));
            filter.setConditionOp(condition);
            filter.setValue(value).setValue2(value2);
            result.add(filter);
        }
        return result;
    }
    /** Resets all filters to And, Equal and empty values without removing the controls. */
    public void clear() {
        for (var info : infos) {
            clearValue(info.control());
            clearValue(info.control2());
            info.boolOpCombo().setValue(BoolOp.And);
            info.conditionOpCombo().setValue(ConditionOp.Equal);
            if (info.booleanValueCombo() != null) {
                info.booleanValueCombo().getSelectionModel().selectFirst();
            }
            show(info.control2(), false);
        }
    }
}
