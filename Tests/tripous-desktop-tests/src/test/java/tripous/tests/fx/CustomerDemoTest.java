/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import javafx.animation.AnimationTimer;
import javafx.application.Platform;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tripous.data.DataColumn;
import tripous.data.DataRow;
import tripous.data.MemTable;
import tripous.desktop.demo.CustomerDemo;
import tripous.desktop.fx.Binder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Exercises the customer and contact grids through the live JavaFX demo. */
class CustomerDemoTest {
    //  ● Private methods
    /** Runs a step on the JavaFX application thread and propagates its result. */
    private static <T> T onFx(Callable<T> action) throws Exception {
        var task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }
    /** Waits for a UI condition on a JavaFX pulse. */
    private static void awaitFx(BooleanSupplier condition, String description) throws Exception {
        var ready = new CountDownLatch(1);
        var timer = onFx(() -> {
            var pulse = new AnimationTimer() {
                /** Signals when the requested state is visible. */
                @Override
                public void handle(long now) {
                    if (condition.getAsBoolean()) {
                        stop();
                        ready.countDown();
                    }
                }
            };
            pulse.start();
            return pulse;
        });
        if (!ready.await(10, TimeUnit.SECONDS)) {
            onFx(() -> {
                timer.stop();
                return null;
            });
            throw new TimeoutException(description);
        }
    }
    /** Finds a node by its stable demo ID. */
    private static <T> T control(Parent root, String id, Class<T> type) {
        return type.cast(root.lookup("#" + id));
    }
    /** Returns the row grid with the demo's declared item type. */
    @SuppressWarnings("unchecked")
    private static TableView<DataRow> grid(Parent root, String id) {
        return control(root, id, TableView.class);
    }

    //  ● JavaFX lifecycle
    /** Keeps the toolkit running between windows regardless of test order. */
    @BeforeAll
    static void startToolkit() throws Exception {
        var started = new CountDownLatch(1);
        Platform.startup(() -> {
            Platform.setImplicitExit(false);
            started.countDown();
        });
        assertTrue(started.await(10, TimeUnit.SECONDS), "JavaFX did not start");
    }
    /** Shuts the toolkit down after all windows have closed. */
    @AfterAll
    static void stopToolkit() {
        Platform.exit();
    }

    //  ● Calculated fields
    /** Posts on focus loss and verifies calculated values in the field and the rendered grid. */
    @Test
    void calculatedTotalFollowsEditsAndRevert() throws Exception {
        var stage = onFx(Stage::new);
        var tbl = new MemTable("Lines");
        var colUnits = new DataColumn<>("Units", Integer.class);
        var colTotal = new DataColumn<>("Total", Integer.class);
        var edtUnits = onFx(TextField::new);
        var edtTotal = onFx(TextField::new);
        var grid = onFx(TableView<DataRow>::new);
        var bindings = onFx(() -> {
            tbl.addColumn(colUnits);
            tbl.addColumn(colTotal);
            colTotal.setExpression("Units * 10");
            tbl.loadRow(2, null);
            var DS = tbl.dataView();
            edtTotal.setEditable(false);
            return java.util.List.of(Binder.bindNumber(edtUnits, DS, colUnits, Locale.ROOT),
                    Binder.bindNumber(edtTotal, DS, colTotal, Locale.ROOT), Binder.bind(grid, DS, true));
        });
        try {
            onFx(() -> {
                stage.setScene(new Scene(new VBox(edtUnits, edtTotal, grid), 320, 240));
                stage.show();
                stage.requestFocus();
                edtUnits.requestFocus();
                return null;
            });
            awaitFx(edtUnits::isFocused, "The quantity field did not receive focus");
            onFx(() -> {
                edtUnits.setText("7");
                assertEquals(2, tbl.currentRow().get(colUnits));
                assertEquals("20", edtTotal.getText());
                edtTotal.requestFocus();
                return null;
            });
            awaitFx(() -> edtTotal.isFocused() && "70".equals(edtTotal.getText()) && showsTotal(grid, "70"),
                    "The calculated total did not refresh after posting");
            onFx(() -> {
                assertSame(tbl.currentRow(), grid.getSelectionModel().getSelectedItem());
                assertEquals(20, tbl.currentRow().getOriginal(colTotal));
                tbl.rejectChanges();
                return null;
            });
            awaitFx(() -> "2".equals(edtUnits.getText()) && "20".equals(edtTotal.getText()) && showsTotal(grid, "20"),
                    "The original quantity and total did not return after rejection");
        } finally {
            onFx(() -> {
                bindings.forEach(binding -> binding.close());
                stage.close();
                tbl.close();
                return null;
            });
        }
    }
    /** Checks the actual cell text after a pulse rather than invoking the value factory. */
    private static boolean showsTotal(TableView<DataRow> grid, String text) {
        return grid.lookupAll(".table-cell").stream().anyMatch(node ->
                node instanceof javafx.scene.control.TableCell<?, ?> cell && cell.getIndex() == 0
                        && cell.getTableColumn() == grid.getColumns().getLast() && text.equals(cell.getText()));
    }

    //  ● Customer workflow
    /** Searches literal wildcard characters in the real demo and restores the full grid on clearing. */
    @Test
    void filtersCustomerNamesLiterally() throws Exception {
        var stage = onFx(Stage::new);
        var demo = onFx(CustomerDemo::new);
        try {
            onFx(() -> {
                demo.start(stage);
                var root = stage.getScene().getRoot();
                var gridCustomers = grid(root, "gridCustomers");
                var edtFilter = control(root, "edtFilter", TextField.class);
                var first = gridCustomers.getItems().getFirst();
                first.set("Name", "O'Brien%*[]");
                edtFilter.setText("  o'BRIEN%*[]  ");
                assertEquals(List.of(first), gridCustomers.getItems());
                edtFilter.setText("%");
                assertEquals(List.of(first), gridCustomers.getItems());
                edtFilter.setText("aLeX");
                assertEquals(1, gridCustomers.getItems().size());
                assertEquals("Alex", gridCustomers.getItems().getFirst().get("Name"));
                edtFilter.clear();
                assertEquals(3, gridCustomers.getItems().size());
                return null;
            });
        } finally {
            onFx(() -> {
                try {
                    demo.stop();
                } finally {
                    stage.close();
                }
                return null;
            });
        }
    }
    /** Adds a customer and contact, posts field edits on focus loss, and reverts the tree. */
    @Test
    void addsEditsAndRevertsCustomersAndContacts() throws Exception {
        runCustomerWorkflow();
    }
    /** Drives the shown demo and closes its bindings and window afterward. */
    private static void runCustomerWorkflow() throws Exception {
        var stage = onFx(Stage::new);
        var demo = onFx(CustomerDemo::new);
        try {
            var root = onFx(() -> {
                demo.start(stage);
                stage.requestFocus();
                return stage.getScene().getRoot();
            });
            var gridCustomers = onFx(() -> grid(root, "gridCustomers"));
            var gridContacts = onFx(() -> grid(root, "gridContacts"));
            var edtName = onFx(() -> control(root, "edtName", TextField.class));
            var edtContact = onFx(() -> control(root, "edtContact", TextField.class));

            var original = onFx(() -> {
                var row = gridCustomers.getItems().getFirst();
                control(root, "btnNew", Button.class).fire();
                return row;
            });
            awaitFx(() -> gridCustomers.getEditingCell() != null
                    && stage.getScene().getFocusOwner() instanceof TextField,
                    "The new customer's in-place editor did not receive focus");
            var added = onFx(() -> {
                var row = gridCustomers.getSelectionModel().getSelectedItem();
                assertNotNull(row);
                assertEquals(4, gridCustomers.getItems().size());
                var editor = (TextField) stage.getScene().getFocusOwner();
                editor.setText("New Customer");
                edtContact.requestFocus();
                return row;
            });
            awaitFx(() -> edtContact.isFocused(), "The contact field did not receive focus");
            onFx(() -> {
                assertEquals("New Customer", added.get("Name"));
                assertSame(added, gridCustomers.getSelectionModel().getSelectedItem());
                edtContact.setText("New Contact");
                control(root, "btnAddContact", Button.class).fire();
                assertEquals(1, gridContacts.getItems().size());
                var contact = gridContacts.getItems().getFirst();
                assertEquals("New Contact", contact.get("Contact"));
                assertEquals(added.get("Id"), contact.get("CustomerId"));
                gridCustomers.getSelectionModel().clearAndSelect(0, gridCustomers.getColumns().getFirst());
                assertSame(original, gridCustomers.getSelectionModel().getSelectedItem());
                edtName.requestFocus();
                return null;
            });
            awaitFx(() -> edtName.isFocused(), "The customer name field did not receive focus");
            onFx(() -> {
                edtName.setText("Dana Edited");
                assertEquals("Dana", original.get("Name"));
                edtContact.requestFocus();
                return null;
            });
            awaitFx(() -> edtContact.isFocused(), "The name field did not lose focus");
            onFx(() -> {
                assertEquals("Dana Edited", original.get("Name"));
                var btnRevert = control(root, "btnRevert", Button.class);
                assertFalse(btnRevert.isDisabled());
                btnRevert.fire();
                assertEquals("Dana", original.get("Name"));
                assertEquals("Dana", edtName.getText());
                assertEquals(3, gridCustomers.getItems().size());
                assertFalse(gridCustomers.getItems().contains(added));
                assertEquals(2, gridContacts.getItems().size());
                assertFalse(gridContacts.getItems().getFirst().table().rows().stream()
                        .anyMatch(row -> "New Contact".equals(row.get("Contact"))));
                assertTrue(btnRevert.isDisabled());
                return null;
            });
        } finally {
            onFx(() -> {
                try {
                    demo.stop();
                } finally {
                    stage.close();
                }
                return null;
            });
        }
    }
}
