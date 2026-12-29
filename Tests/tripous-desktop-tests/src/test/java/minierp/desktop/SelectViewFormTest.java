/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.desktop;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import minierp.desktop.common.SelectViewForm;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tripous.data.*;
import tripous.desktop.fx.FormContext;
import tripous.desktop.fx.FormDisplayMode;
import tripous.desktop.fx.MessageBox;
import tripous.tests.fx.FxTest;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises delayed local and remote results through the FXML workspace. */
class SelectViewFormTest extends FxTest {
    private final List<JsonSelectFilters> requests = new ArrayList<>();
    private final List<CompletableFuture<DataTable>> loads = new ArrayList<>();
    private SelectViewForm form;
    private TableView<?> grid;

    //  ● Fixture
    /** Opens the tab with a loader controlled by the test. */
    private void open(boolean filtered) throws Exception {
        var select = new SelectDef().setUseFilters(filtered);
        select.addFilter("Code", "Code", DataFieldType.String, BoolOp.Or, ConditionOp.Between, "Code");
        var source = new SelectViewForm.Source(new SelectViewDef().setSelect(select), values -> {
            requests.add(values);
            var result = new CompletableFuture<DataTable>();
            loads.add(result);
            return result;
        });
        var startup = onFx(() -> {
            form = new SelectViewForm();
            new Scene(form, 1000, 650);
            var stage = form.setup(FormContext.create(SelectViewForm.class, FormDisplayMode.TabItem, null, source));
            form.applyCss();
            form.layout();
            grid = (TableView<?>) form.lookup("#gridResults");
            return stage;
        });
        if (startup.toCompletableFuture().isDone()) {
            startup.toCompletableFuture().join();
        }
        assertTrue(requests.getFirst().isEmpty());
        loads.getFirst().complete(result("Initial"));
        startup.toCompletableFuture().get(10, TimeUnit.SECONDS);
    }
    /** Returns a single-row query result. */
    private DataTable result(String text) {
        var tbl = new DataTable();
        tbl.addColumn(new DataColumn<>("Code", String.class));
        tbl.addRow(text);
        tbl.acceptChanges();
        return tbl;
    }
    /** Finds a named toolbar button. */
    private Button button(String name) {
        return (Button) form.lookup("#btn" + name);
    }
    /** Closes the workspace after each test. */
    @AfterEach
    void release() throws Exception {
        onFx(() -> {
            if (form != null && !form.isDisposed()) {
                form.closeForm();
            }
            return null;
        });
    }

    //  ● Query lifecycle
    /** Checks filter values, command exclusion, the retained sidebar and result ownership. */
    @Test
    void filterAndClear() throws Exception {
        open(true);
        var tblFiltered = result("B");
        onFx(() -> {
            assertFalse(grid.isEditable());
            assertEquals(0, grid.getSelectionModel().getSelectedIndex());
            var split = (SplitPane) form.getCenter();
            double width = split.getItems().getFirst().getBoundsInParent().getWidth();
            assertEquals(310, width, 6);
            split.setDividerPosition(0, 0.4);
            form.layout();
            double resized = split.getItems().getFirst().getBoundsInParent().getWidth();
            assertTrue(resized > width);
            var row = (VBox) form.lookup(".sql-filter");
            var from = (TextField) row.getChildren().get(1);
            var to = (TextField) row.getChildren().get(2);
            from.setText("A");
            to.setText("C");
            button("ToggleFilters").fire();
            assertEquals(1, split.getItems().size());
            button("ToggleFilters").fire();
            assertEquals(2, split.getItems().size());
            form.layout();
            assertEquals(resized, split.getItems().getFirst().getBoundsInParent().getWidth(), 6);
            button("Refresh").fire();
            assertTrue(button("Refresh").isDisabled());
            assertTrue(button("ClearFilters").isDisabled());
            button("ClearFilters").fire();
            assertEquals("A", from.getText());
            assertEquals(2, requests.size());
            var filter = requests.getLast().getFirst();
            assertEquals("Code", filter.name());
            assertEquals("Or", filter.boolOp());
            assertEquals("Between", filter.conditionOp());
            assertEquals("A", filter.value());
            assertEquals("C", filter.value2());
            return null;
        });
        loads.getLast().complete(tblFiltered);
        awaitFx(() -> !button("ClearFilters").isDisabled(), "Filtered result");
        onFx(() -> {
            assertSame(tblFiltered.rows().getFirst(), grid.getItems().getFirst());
            button("ClearFilters").fire();
            assertEquals(3, requests.size());
            assertTrue(requests.getLast().isEmpty());
            return null;
        });
        var tblReset = result("All");
        loads.getLast().complete(tblReset);
        awaitFx(() -> !button("Refresh").isDisabled(), "Reset result");
        assertThrows(IllegalStateException.class, tblFiltered::defaultView);
        onFx(() -> {
            button("Close").fire();
            assertTrue(form.isDisposed());
            assertTrue(grid.getItems().isEmpty());
            return null;
        });
        assertThrows(IllegalStateException.class, tblReset::defaultView);
    }
    /** Discards a result delivered after the unfiltered workspace closes. */
    @Test
    void lateResult() throws Exception {
        open(false);
        onFx(() -> {
            assertNull(button("ClearFilters"));
            assertNull(button("ToggleFilters"));
            assertEquals(1, ((SplitPane) form.getCenter()).getItems().size());
            button("Refresh").fire();
            button("Close").fire();
            return null;
        });
        var tblLate = result("Late");
        loads.getLast().complete(tblLate);
        onFx(() -> {
            assertThrows(IllegalStateException.class, tblLate::defaultView);
            assertTrue(grid.getItems().isEmpty());
            return null;
        });
    }
    /** Preserves the previous rows and restores commands after a rejected request. */
    @Test
    void failedLoad() throws Exception {
        open(true);
        var original = onFx(() -> {
            button("Refresh").fire();
            return grid.getItems().getFirst();
        });
        loads.getLast().completeExceptionally(new IllegalStateException("Query failed"));
        awaitFx(() -> Window.getWindows().stream().anyMatch(MessageBox.class::isInstance), "Query error");
        onFx(() -> {
            var dialog = Window.getWindows().stream().filter(MessageBox.class::isInstance).findFirst().orElseThrow();
            dialog.getScene().getRoot().lookupAll(".button").stream().filter(Button.class::isInstance)
                    .map(Button.class::cast).filter(item -> "Close".equals(item.getText())).findFirst().orElseThrow().fire();
            return null;
        });
        awaitFx(() -> !button("ClearFilters").isDisabled(), "Query commands");
        onFx(() -> {
            assertSame(original, grid.getItems().getFirst());
            assertFalse(button("Refresh").isDisabled());
            return null;
        });
    }
}
