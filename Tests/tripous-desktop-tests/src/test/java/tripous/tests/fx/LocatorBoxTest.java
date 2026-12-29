/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Popup;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.data.DataColumn;
import tripous.data.DataFieldType;
import tripous.data.Db;
import tripous.data.DbConfig;
import tripous.data.DbConnectionInfo;
import tripous.data.DbSchemas;
import tripous.data.LocatorDef;
import tripous.data.LocatorMapPlan;
import tripous.data.LocatorRequest;
import tripous.data.LocatorResult;
import tripous.data.LocatorResultStatus;
import tripous.data.MemTable;
import tripous.data.SqlStore;
import tripous.desktop.fx.LocatorBox;
import tripous.desktop.fx.MessageBox;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises standalone locator editing, selection and asynchronous lifetime. */
class LocatorBoxTest extends FxTest {
    private final List<LocatorRequest> requests = new ArrayList<>();
    private final List<CompletableFuture<LocatorResult>> pending = new ArrayList<>();
    private final List<String> selected = new ArrayList<>();
    private Stage stage;
    private LocatorBox box;
    private TextField edtCode;
    private TextField edtName;

    //  ● Fixture
    /** Displays a searchable code and a display-only name. */
    @BeforeEach
    void open() throws Exception {
        onFx(() -> {
            var def = new LocatorDef();
            def.setName("Countries");
            def.setSource("Country").setOrderBy("Id").setMinimumSearchLength(2).setMaximumResultCount(10);
            def.add("Id", DataFieldType.Integer);
            def.addFields("Code", "Name");
            def.addSearchFields("Code");
            def.addResultFields("Id", "Code", "Name");
            def.addListVisibleFields("Name", "Code");
            box = new LocatorBox();
            box.setLocatorDef(def);
            box.setRemoteSearchAsync(request -> {
                requests.add(request);
                var future = new CompletableFuture<LocatorResult>();
                pending.add(future);
                return future;
            });
            box.addRowSelectedListener(row -> selected.add(row.get("Name").toString()));
            edtCode = (TextField) box.getChildren().getFirst();
            edtName = (TextField) box.getChildren().get(1);
            stage = new Stage();
            stage.setScene(new Scene(box, 480, 40));
            stage.show();
            return null;
        });
    }
    /** Releases all windows and bindings even after a failed assertion. */
    @AfterEach
    void close() throws Exception {
        onFx(() -> {
            box.close();
            stage.close();
            return null;
        });
    }
    /** Returns one or two owned source rows. */
    private static LocatorResult result(boolean multiple) {
        var tbl = new MemTable("Countries");
        tbl.addColumn(new DataColumn<>("Id", Integer.class));
        tbl.addColumn(new DataColumn<>("Code", String.class));
        tbl.addColumn(new DataColumn<>("Name", String.class));
        tbl.loadRow(1, "GR?", "Greece");
        if (multiple) {
            tbl.loadRow(2, "IT", "Italy");
        }
        var result = new LocatorResult();
        result.setTable(tbl);
        result.setStatus(multiple ? LocatorResultStatus.MultipleResults : LocatorResultStatus.SingleResult);
        return result;
    }
    /** Simulates an edit and lets the queued search run. */
    private void enter(String text) throws Exception {
        onFx(() -> {
            edtCode.replaceText(0, edtCode.getLength(), text);
            return null;
        });
        onFx(() -> null);
    }
    /** Finds the actual result grid of this owner. */
    private TableView<?> grid() {
        return Window.getWindows().stream().filter(Popup.class::isInstance).map(Popup.class::cast)
                .filter(popup -> popup.getOwnerWindow() == stage && popup.isShowing())
                .map(popup -> (TableView<?>) popup.getContent().getFirst()).findFirst().orElse(null);
    }
    /** Sends the navigation key to the result grid. */
    private void press(KeyCode key) {
        grid().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", key, false, false, false, false));
    }

    //  ● Local search
    /** Exercises the registered default SQL engine with a real SQLite table. */
    @Test
    void searchesLocally(@TempDir Path directory) throws Exception {
        var connection = new DbConnectionInfo();
        connection.setName("LocatorBox." + UUID.randomUUID());
        connection.setConnectionString("Database=" + directory.resolve("locator.db"));
        var previous = DbConfig.defaultConnectionName();
        Db.connections().add(connection);
        try {
            DbConfig.setDefaultConnectionName(connection.name());
            var store = new SqlStore(connection);
            store.execSql("create table Country(Id integer primary key, Code text, Name text)");
            store.execSql("insert into Country values (1,'GR','Greece'), (2,'IT','Italy')");
            onFx(() -> {
                box.setRemoteSearchAsync(null);
                return null;
            });
            enter("GR?");
            onFx(() -> {
                assertEquals(List.of("Greece"), selected);
                assertEquals("GR", edtCode.getText());
                assertEquals(1, ((Number) box.keyValue()).intValue());
                return null;
            });
            enter("?");
            onFx(() -> {
                assertEquals(2, grid().getItems().size());
                assertEquals("Name", grid().getColumns().getFirst().getId());
                assertFalse(grid().isEditable());
                grid().getSelectionModel().clearAndSelect(1);
                press(KeyCode.ENTER);
                assertNull(grid());
                assertEquals("Italy", edtName.getText());
                assertEquals(List.of("Greece", "Italy"), selected);
                return null;
            });
        } finally {
            DbConfig.setDefaultConnectionName(previous);
            Db.connections().remove(connection.name());
            DbSchemas.remove(connection.name());
        }
    }

    //  ● Display and request mapping
    /** Prompts identify searchable editors only and never replace stored text. */
    @Test
    void promptsFollowEditability() throws Exception {
        onFx(() -> {
            assertEquals("Code", edtCode.getPromptText());
            assertEquals("", edtName.getPromptText());
            box.setTargetBoxValue("Code", "GR");
            box.setReadOnly(true);
            assertEquals("", edtCode.getPromptText());
            assertEquals("GR", edtCode.getText());
            box.setReadOnly(false);
            assertEquals("Code", edtCode.getPromptText());
            assertEquals("GR", edtCode.getText());
            assertEquals("", edtName.getPromptText());
            box.setReadOnly(true);
            box.rebuild();
            var edt = (TextField) box.getChildren().getFirst();
            assertEquals("", edt.getPromptText());
            box.setReadOnly(false);
            assertEquals("Code", edt.getPromptText());
            return null;
        });
    }
    /** Programmatic display, including a selected result ending in '?', never searches. */
    @Test
    void distinguishesDisplayFromInput() throws Exception {
        onFx(() -> {
            assertEquals(3, box.getChildren().size());
            assertSame(box.menuButton(), box.getChildren().getLast());
            assertTrue(edtCode.isEditable());
            assertFalse(edtName.isEditable());
            box.setReadOnly(true);
            assertFalse(edtCode.isEditable());
            box.setTargetBoxValue("code", "Stored?");
            box.setReadOnly(false);
            box.setKeyValue(9);
            try (var source = result(false)) {
                box.refreshTargetBoxes(source.table().currentRow());
                assertEquals("GR?", edtCode.getText());
                var plan = new LocatorMapPlan();
                plan.add("Code", "Code");
                box.refreshTargetBoxes(source.table().currentRow(), plan);
                assertEquals("", edtName.getText());
            }
            box.setTargetBoxValue("CODE", "Other?");
            return null;
        });
        enter("  GR??  ");
        onFx(() -> {
            assertEquals(1, requests.size());
            var request = requests.getFirst();
            assertEquals("Countries", request.context().locatorName());
            assertEquals("Code", request.searchField());
            assertEquals("GR", request.searchTerm());
            assertTrue(request.isMultiRow());
            return null;
        });
        var match = result(false);
        pending.getFirst().complete(match);
        onFx(() -> {
            assertEquals(1, box.keyValue());
            assertEquals("GR?", edtCode.getText());
            assertEquals(List.of("Greece"), selected);
            assertNull(match.table());
            return null;
        });
        onFx(() -> {
            assertEquals(1, requests.size());
            box.clearTargetBoxes();
            assertEquals("", edtCode.getText());
            assertEquals(1, box.keyValue());
            box.setLocatorDef(null);
            assertTrue(box.getChildren().isEmpty());
            return null;
        });
    }

    /** Allows a complete JavaFX turn after each independent programmatic update. */
    @Test
    void ignoresStoredQuestionMarks() throws Exception {
        try (var source = result(false)) {
            var row = source.table().currentRow();
            var plan = new LocatorMapPlan();
            plan.add("Code", "Code");
            for (Runnable update : List.<Runnable>of(
                    () -> box.setTargetBoxValue("Code", "Code?"),
                    () -> box.refreshTargetBoxes(row),
                    () -> box.setTargetBoxValue("Name", "Name?"),
                    () -> box.setTargetBoxValue("Code", "Other?"),
                    () -> box.refreshTargetBoxes(row, plan),
                    () -> {
                        box.setReadOnly(true);
                        box.setTargetBoxValue("Code", "Locked?");
                    })) {
                onFx(() -> {
                    update.run();
                    return null;
                });
                onFx(() -> {
                    assertTrue(requests.isEmpty());
                    return null;
                });
            }
        }
    }

    //  ● Remote search
    /** New edits, row navigation, locking and disposal invalidate outstanding work. */
    @Test
    void discardsStaleResults() throws Exception {
        try (var tbl = new MemTable("Orders")) {
            tbl.addColumn(new DataColumn<>("Id", Integer.class));
            var first = tbl.loadRow(1);
            tbl.loadRow(2);
            onFx(() -> {
                box.setContextRowProvider(tbl.dataView());
                return null;
            });
            enter("A?");
            enter("B?");
            var old = result(true);
            pending.get(1).complete(result(false));
            pending.get(0).complete(old);
            onFx(() -> {
                assertSame(first, requests.getFirst().context().params().get("Row"));
                assertSame(first, requests.getFirst().context().params().get("DataRow"));
                assertNull(old.table());
                assertNull(grid());
                assertEquals(1, selected.size());
                return null;
            });
            enter("C?");
            onFx(() -> {
                tbl.dataView().last();
                tbl.dataView().first();
                return null;
            });
            var moved = result(false);
            pending.get(2).complete(moved);
            enter("D?");
            onFx(() -> {
                box.setReadOnly(true);
                box.setReadOnly(false);
                return null;
            });
            var locked = result(false);
            pending.get(3).complete(locked);
            enter("E?");
            onFx(() -> {
                box.close();
                return null;
            });
            var closed = result(false);
            pending.get(4).complete(closed);
            onFx(() -> {
                assertNull(moved.table());
                assertNull(locked.table());
                assertNull(closed.table());
                assertEquals(1, selected.size());
                return null;
            });
        }
    }
    /** Rebuilding detaches the old editor even when the new field searches for the same term. */
    @Test
    void rejectsReplacedEditor() throws Exception {
        enter("GR?");
        onFx(() -> {
            var edtOld = edtCode;
            box.rebuild();
            edtCode = (TextField) box.getChildren().getFirst();
            edtCode.setText("GR?");
            edtOld.setText("Obsolete?");
            return null;
        });
        var old = result(true);
        onFx(() -> {
            assertEquals(2, requests.size());
            assertEquals("GR", requests.getLast().searchTerm());
            return null;
        });
        pending.getFirst().complete(old);
        pending.getLast().complete(result(false));
        onFx(() -> {
            assertNull(old.table());
            assertNull(grid());
            assertEquals(List.of("Greece"), selected);
            return null;
        });
    }
    /** The most recent editor wins even if a different field issued an identical search. */
    @Test
    void switchesSearchFields() throws Exception {
        onFx(() -> {
            box.locatorDef().addSearchFields("Name");
            box.rebuild();
            edtCode = (TextField) box.getChildren().getFirst();
            edtName = (TextField) box.getChildren().get(1);
            return null;
        });
        enter("GR?");
        onFx(() -> {
            edtName.setText("GR?");
            return null;
        });
        onFx(() -> {
            assertEquals("Code", requests.getFirst().searchField());
            assertEquals("Name", requests.getLast().searchField());
            return null;
        });
        var matches = result(true);
        pending.getLast().complete(matches);
        pending.getFirst().complete(result(false));
        onFx(() -> {
            assertNotNull(grid());
            assertTrue(selected.isEmpty());
            edtName.setEditable(false);
            assertNull(grid());
            assertNull(matches.table());
            return null;
        });
    }
    /** Losing editability invalidates the search even if the editor is immediately reused. */
    @Test
    void rejectsEndedEdit() throws Exception {
        enter("GR?");
        onFx(() -> {
            edtCode.setEditable(false);
            edtCode.setEditable(true);
            return null;
        });
        var late = result(false);
        pending.getFirst().complete(late);
        onFx(() -> {
            assertNull(late.table());
            assertTrue(selected.isEmpty());
            assertNull(box.keyValue());
            return null;
        });
    }
    /** The detail grid filter preference does not affect a standalone locator. */
    @Test
    void keepsStandalonePopupUnfiltered() throws Exception {
        var settings = tripous.desktop.fx.Ui.settings();
        boolean previous = settings.showLocatorGridFilterPanel();
        try {
            settings.setShowLocatorGridFilterPanel(true);
            enter("A?");
            pending.getFirst().complete(result(true));
            onFx(() -> {
                assertNull(grid().getColumns().getFirst().getGraphic());
                press(KeyCode.ESCAPE);
                assertNull(grid());
                return null;
            });
        } finally {
            settings.setShowLocatorGridFilterPanel(previous);
        }
    }
    /** Escape cancels and double-click commits the clicked match. */
    @Test
    void handlesPopupGestures() throws Exception {
        enter("A?");
        var matches = result(true);
        pending.getFirst().complete(matches);
        onFx(() -> {
            press(KeyCode.ESCAPE);
            assertNull(grid());
            assertNull(matches.table());
            assertTrue(selected.isEmpty());
            return null;
        });
        enter("B?");
        pending.getLast().complete(result(true));
        onFx(() -> {
            var grid = grid();
            grid.applyCss();
            grid.layout();
            var row = grid.lookupAll(".table-row-cell").stream().filter(TableRow.class::isInstance)
                    .map(TableRow.class::cast).filter(item -> item.getIndex() == 1).findFirst().orElseThrow();
            row.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 1, 1, 1, 1, MouseButton.PRIMARY, 2,
                    false, false, false, false, false, false, false, false, false, true, null));
            assertEquals(List.of("Italy"), selected);
            assertEquals(2, box.keyValue());
            assertNull(grid());
            return null;
        });
    }
    /** Editing without a new trigger invalidates failures and locking closes live results. */
    @Test
    void invalidatesFailuresAndOpenResults() throws Exception {
        enter("A?");
        enter("plain");
        pending.getFirst().completeExceptionally(new IllegalArgumentException("Obsolete"));
        enter("B?");
        var matches = result(true);
        pending.getLast().complete(matches);
        onFx(() -> {
            assertFalse(Window.getWindows().stream().anyMatch(MessageBox.class::isInstance));
            assertNotNull(grid());
            box.setReadOnly(true);
            assertNull(grid());
            assertNull(matches.table());
            assertTrue(selected.isEmpty());
            return null;
        });
    }
    /** Empty and oversized searches report information without changing the selection. */
    @Test
    void reportsMissingAndExcessMatches() throws Exception {
        for (var status : List.of(LocatorResultStatus.NoResult, LocatorResultStatus.TooManyResults)) {
            enter(status + "?");
            var result = new LocatorResult();
            result.setStatus(status);
            result.setMessage("Narrow the search.");
            pending.getLast().complete(result);
            onFx(() -> {
                var dialog = Window.getWindows().stream().filter(MessageBox.class::isInstance)
                        .map(MessageBox.class::cast).findFirst().orElseThrow();
                dialog.getScene().getRoot().lookupAll(".button").stream().map(Button.class::cast)
                        .filter(btn -> "Close".equals(btn.getText())).findFirst().orElseThrow().fire();
                assertNull(grid());
                assertTrue(selected.isEmpty());
                return null;
            });
        }
    }
}
