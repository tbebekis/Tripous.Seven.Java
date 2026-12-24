/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import javafx.scene.Scene;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.data.BoolOp;
import tripous.data.ConditionOp;
import tripous.data.DataFieldType;
import tripous.data.Db;
import tripous.data.DbConnectionInfo;
import tripous.data.DbSchemas;
import tripous.data.ModuleDef;
import tripous.data.SelectDef;
import tripous.data.SqlFilterDefs;
import tripous.data.SqlStore;
import tripous.desktop.fx.SqlFilterPanelHandler;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises dynamic filter editing and parameterized selection with JavaFX controls. */
class SqlFilterPanelHandlerTest extends FxTest {
    //  ● Panel lifecycle
    /** Displays initial criteria without changing tags, names or source values. */
    @Test
    void buildsAndReplacesFilters() throws Exception {
        onFx(() -> {
            var panel = new VBox();
            var handler = new SqlFilterPanelHandler(panel);
            var infos = handler.filterInfos();
            var defs = new SqlFilterDefs();
            defs.setAllowDuplicateNames(true);
            var source = defs.add("City").setValue("Athens").setConditionOp(ConditionOp.Contains);
            var tag = new Object();
            source.setTag(tag);
            defs.add("City").setValue("London").setBoolOp(BoolOp.Or);
            handler.createFilterControls(defs);
            var stage = new Stage();
            try {
                stage.setScene(new Scene(panel, 380, 300));
                stage.show();
                assertEquals(2, panel.getChildren().size());
                assertEquals(2, infos.size());
                assertThrows(UnsupportedOperationException.class, infos::clear);
                var info = infos.getFirst();
                assertSame(source, info.filterDef());
                assertTrue(panel.lookupAll(".label").stream().anyMatch(node ->
                        node instanceof Label lbl && lbl.getLabelFor() == info.control()
                                && lbl.getText().equals(source.title())));
                assertEquals(List.of(ConditionOp.Equal, ConditionOp.Contains, ConditionOp.StartsWith,
                        ConditionOp.EndsWith), info.conditionOpCombo().getItems());
                assertFalse(info.control2().isManaged());
                ((TextField) info.control()).setText("  York ");
                var values = handler.collectValues();
                assertTrue(values.allowDuplicateNames());
                assertEquals(2, values.size());
                assertNotSame(source, values.get(0));
                assertEquals("  York ", values.get(0).value());
                assertEquals("London", values.get(1).value());
                assertEquals(BoolOp.Or, values.get(1).boolOp());
                assertEquals("Athens", source.value());
                assertSame(tag, source.tag());
                handler.createFilterControls(null);
                assertTrue(infos.isEmpty());
                assertTrue(panel.getChildren().isEmpty());
                assertTrue(handler.collectValues().isEmpty());
            } finally {
                stage.close();
            }
            return null;
        });
    }
    /** Parses a second number only while its Between editor is active. */
    @Test
    void ignoresInvalidHiddenBound() throws Exception {
        onFx(() -> {
            var defs = new SqlFilterDefs();
            defs.add("Qty", null, DataFieldType.Integer, BoolOp.Or, ConditionOp.Between).setValue(12);
            var handler = new SqlFilterPanelHandler(new VBox());
            handler.createFilterControls(defs);
            var info = handler.filterInfos().getFirst();
            assertTrue(info.control2().isVisible());
            assertTrue(handler.collectValues().isEmpty());
            var edtUpper = (TextField) info.control2();
            edtUpper.setText("invalid");
            for (var op : List.of(ConditionOp.Equal, ConditionOp.GreaterOrEqual, ConditionOp.LessOrEqual)) {
                info.conditionOpCombo().setValue(op);
                assertFalse(edtUpper.isVisible());
                assertFalse(edtUpper.isManaged());
                var value = handler.collectValues().get(0);
                assertEquals(op, value.conditionOp());
                assertEquals(12, value.value());
                assertNull(value.value2());
            }
            info.conditionOpCombo().setValue(ConditionOp.Between);
            assertTrue(edtUpper.isManaged());
            assertThrows(NumberFormatException.class, handler::collectValues);
            edtUpper.setText("25");
            assertEquals(25, handler.collectValues().get(0).value2());
            handler.clear();
            assertEquals(BoolOp.And, info.boolOpCombo().getValue());
            assertEquals(ConditionOp.Equal, info.conditionOpCombo().getValue());
            assertFalse(edtUpper.isVisible());
            assertEquals("", edtUpper.getText());
            assertTrue(handler.collectValues().isEmpty());
            return null;
        });
    }
    /** String ranges are available only for descriptors originally configured as Between. */
    @Test
    void retainsExplicitStringRanges() throws Exception {
        onFx(() -> {
            var defs = new SqlFilterDefs();
            defs.add("Code").setConditionOp(ConditionOp.Between).setValue("A").setValue2("Z");
            defs.add("Other").setConditionOp(ConditionOp.In).setValue("\u00a0");
            var handler = new SqlFilterPanelHandler(new VBox());
            handler.createFilterControls(defs);
            assertEquals(ConditionOp.Equal, handler.filterInfos().get(1).conditionOpCombo().getValue());
            var values = handler.collectValues();
            assertEquals(1, values.size());
            assertEquals(ConditionOp.Between, values.get(0).conditionOp());
            assertEquals("Z", values.get(0).value2());
            return null;
        });
    }

    //  ● Typed values
    /** Preserves numeric precision and validates complete localized input. */
    @Test
    void usesFormattingLocale() throws Exception {
        onFx(() -> {
            var previous = Locale.getDefault(Locale.Category.FORMAT);
            try {
                Locale.setDefault(Locale.Category.FORMAT, Locale.GERMANY);
                var defs = new SqlFilterDefs();
                defs.add("Key", null, DataFieldType.Int64).setValue(Long.MAX_VALUE);
                var price = new BigDecimal("12345.67890123456789");
                defs.add("Price", null, DataFieldType.Decimal).setValue(price);
                defs.add("Cost", null, DataFieldType.Decimal_);
                defs.add("Ratio", null, DataFieldType.Double);
                var handler = new SqlFilterPanelHandler(new VBox());
                handler.createFilterControls(defs);
                var infos = handler.filterInfos();
                ((TextField) infos.get(2).control()).setText("1.234,56");
                ((TextField) infos.get(3).control()).setText("-0,125");
                var values = handler.collectValues();
                assertEquals(Long.MAX_VALUE, values.get(0).value());
                assertEquals(price, values.get(1).value());
                assertEquals(new BigDecimal("1234.56"), values.get(2).value());
                assertEquals(-0.125, values.get(3).value());
                var edtKey = (TextField) infos.getFirst().control();
                edtKey.setText("9223372036854775808");
                assertThrows(ArithmeticException.class, handler::collectValues);
                edtKey.setText("12xyz");
                assertThrows(NumberFormatException.class, handler::collectValues);
            } finally {
                Locale.setDefault(Locale.Category.FORMAT, previous);
            }
            return null;
        });
    }
    /** Reads pending typed dates and returns timestamps at the selected day's start. */
    @Test
    void readsDateEditors() throws Exception {
        onFx(() -> {
            var defs = new SqlFilterDefs();
            var date = LocalDate.of(2026, 12, 24);
            defs.add("Day", null, DataFieldType.Date).setValue(date);
            defs.add("Created", null, DataFieldType.DateTime, BoolOp.And, ConditionOp.Between)
                    .setValue(date.atTime(12, 30)).setValue2(date.plusDays(2));
            var handler = new SqlFilterPanelHandler(new VBox());
            handler.createFilterControls(defs);
            var values = handler.collectValues();
            assertEquals(date, values.get(0).value());
            assertEquals(date.atStartOfDay(), values.get(1).value());
            assertEquals(date.plusDays(2).atStartOfDay(), values.get(1).value2());
            var picker = (DatePicker) handler.filterInfos().getFirst().control();
            picker.getEditor().setText("2026-12-25");
            assertEquals(date.plusDays(1), handler.collectValues().get(0).value());
            picker.getEditor().setText("invalid");
            assertThrows(java.time.format.DateTimeParseException.class, handler::collectValues);
            handler.clear();
            assertTrue(handler.collectValues().isEmpty());
            return null;
        });
    }

    //  ● Database integration
    /** Builds a real parameterized SQLite query including integer Boolean semantics. */
    @Test
    void selectsWithCollectedFilters(@TempDir Path directory) throws Exception {
        var connection = new DbConnectionInfo();
        connection.setName("Filters." + UUID.randomUUID());
        connection.setConnectionString("Database=" + directory.resolve("filters.db"));
        var store = new SqlStore(connection);
        store.execSql("create table Customers (Id integer primary key, Name text, Active integer)");
        store.execSql("insert into Customers values (1,'O''Brien',-7),(2,'O''Brien',0),(3,'O''Brien',null),(4,'Other',1)");
        var criteria = onFx(() -> {
            var defs = new SqlFilterDefs();
            defs.add("Name").setConditionOp(ConditionOp.Contains).setValue("O'B");
            defs.add("Active", null, DataFieldType.Boolean).setValue(-7);
            var handler = new SqlFilterPanelHandler(new VBox());
            handler.createFilterControls(defs);
            var info = handler.filterInfos().getLast();
            assertFalse(info.conditionOpCombo().isVisible());
            assertFalse(info.control2().isManaged());
            assertEquals("True", info.booleanValueCombo().getValue());
            var active = handler.collectValues();
            assertEquals(1, active.get(1).value());
            info.booleanValueCombo().getSelectionModel().select(2);
            var inactive = handler.collectValues();
            assertEquals(0, inactive.get(1).value());
            info.booleanValueCombo().getSelectionModel().selectFirst();
            var all = handler.collectValues();
            assertEquals(1, all.size());
            handler.clear();
            assertEquals("All", info.booleanValueCombo().getValue());
            return List.of(active, inactive, all);
        });
        var moduleDef = new ModuleDef();
        moduleDef.setName("Customers");
        moduleDef.setConnectionName(connection.name());
        moduleDef.table().setName("Customers");
        moduleDef.table().addIntegerId();
        moduleDef.table().addString("Name", 40);
        moduleDef.table().addInteger("Active");
        var select = new SelectDef().setSqlText("select Id, Name, Active from Customers order by Id");
        Db.connections().add(connection);
        try (var module = moduleDef.create()) {
            assertEquals(1, module.listSelect(select, criteria.get(0)));
            assertEquals(1, ((Number) module.listTable().rows().getFirst().get("Id")).intValue());
            assertEquals(2, module.listSelect(select, criteria.get(1)));
            assertEquals(2, ((Number) module.listTable().rows().getFirst().get("Id")).intValue());
            assertEquals(3, module.listSelect(select, criteria.get(2)));
        } finally {
            Db.connections().remove(connection.name());
            DbSchemas.remove(connection.name());
        }
    }
}
