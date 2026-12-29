/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Popup;
import javafx.stage.Window;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tripous.data.DataColumn;
import tripous.data.DataFieldType;
import tripous.data.DataRow;
import tripous.data.FieldDef;
import tripous.data.LocatorDef;
import tripous.data.LocatorRequest;
import tripous.data.LocatorResult;
import tripous.data.LocatorResultStatus;
import tripous.data.LookupDef;
import tripous.data.LookupItem;
import tripous.data.LookupSource;
import tripous.data.MemTable;
import tripous.data.ModuleDef;
import tripous.data.TableDef;
import tripous.desktop.fx.FormDef;
import tripous.desktop.fx.IDetailReferenceSource;
import tripous.desktop.fx.IRegistryItemFinder;
import tripous.desktop.fx.ItemPage;
import tripous.desktop.fx.LocatorBox;
import tripous.desktop.fx.ReferenceMenuActionType;
import tripous.desktop.fx.UiTableInfo;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises private definitions, field-specific choices and delayed responses without a server. */
class RemoteReferenceTest extends FxTest {
    private final ModuleDef def = new ModuleDef();
    private final LookupDef lookup = new LookupDef();
    private final LocatorDef locator = new LocatorDef();
    private final CompletableFuture<LookupSource> reload = new CompletableFuture<>();
    private final CompletableFuture<LocatorResult> search = new CompletableFuture<>();
    private TableDef profile;
    private TableDef lines;
    private FieldDef requested;
    private LocatorRequest request;
    private int searchCount;
    private Source source;
    private ItemPage page;
    private Stage stage;
    private TableView<DataRow> grid;
    private UiTableInfo root;
    private UiTableInfo one;

    /** Supplies definitions and work tables known only to this opening. */
    private final class Source extends UiItemDetailsTest.Source implements IDetailReferenceSource, IRegistryItemFinder {
        private final Map<FieldDef, LookupSource> choices = new IdentityHashMap<>();

        //  ● Construction
        /** Creates separate work rows for the master, one-to-one and grid sections. */
        Source(ModuleDef definition) {
            super(definition);
            for (var table : definition.getTables()) {
                var tbl = getTable(table.name());
                tbl.addColumn(new DataColumn<>("CountryId", Integer.class));
                tbl.addColumn(new DataColumn<>("CustomerId", Long.class));
                tbl.addColumn(new DataColumn<>("C__Name", String.class));
                if (table == lines) {
                    tbl.addColumn(new DataColumn<>("DestinationId", Integer.class));
                    tbl.loadRow(1, 10L, "Original", 1);
                    tbl.loadRow(1, 11L, "Other", 1);
                } else {
                    tbl.loadRow(1, 10L, "Original");
                    tbl.loadRow(1, 11L, "Other");
                }
            }
        }

        //  ● Definitions
        /** No reference dialog is needed. */
        @Override
        public FormDef findForm(String name) {
            return null;
        }
        /** Returns the current module. */
        @Override
        public ModuleDef findModule(String name) {
            return def.name().equalsIgnoreCase(name) ? def : null;
        }
        /** Resolves the private lookup. */
        @Override
        public LookupDef findLookup(String name) {
            return lookup.name().equalsIgnoreCase(name) ? lookup : null;
        }
        /** Resolves the private locator. */
        @Override
        public LocatorDef findLocator(String name) {
            return locator.name().equalsIgnoreCase(name) ? locator : null;
        }

        //  ● Requests
        /** Uses different labels for fields sharing the same definition. */
        @Override
        public LookupSource getLookup(FieldDef field) {
            return choices.computeIfAbsent(field, key -> choices(key.tableDef().name() + "." + key.name()));
        }
        /** Holds the response until the test has changed the target. */
        @Override
        public CompletionStage<LookupSource> reloadLookupAsync(FieldDef field) {
            requested = field;
            return reload;
        }
        /** Records the exact reference field and search context. */
        @Override
        public CompletionStage<LocatorResult> searchLocatorAsync(FieldDef field, LocatorRequest query) {
            requested = field;
            searchCount++;
            request = query;
            return search;
        }
    }

    //  ● Fixture
    /** Makes a fresh, fully loaded list with no database access. */
    private LookupSource choices(String label) {
        var result = lookup.create();
        result.clearList();
        try {
            result.getList().add(new LookupItem(1, label));
            result.getList().add(new LookupItem(2, "Second"));
        } catch (java.sql.SQLException failure) {
            throw new AssertionError(failure);
        }
        return result;
    }
    /** Returns a single match with a key requiring conversion to Long. */
    private LocatorResult match() {
        var tbl = new MemTable("Customers");
        tbl.addColumn(new DataColumn<>("Id", Integer.class));
        tbl.addColumn(new DataColumn<>("Name", String.class));
        tbl.loadRow(20, "Selected");
        var result = new LocatorResult();
        result.setTable(tbl);
        result.setStatus(LocatorResultStatus.SingleResult);
        return result;
    }
    /** Opens the actual generated layout and keeps both grids and controls visible. */
    @BeforeEach
    void open() throws Exception {
        onFx(() -> {
            lookup.setName("RemoteCountries");
            locator.setName("RemoteCustomers");
            locator.add("Id", DataFieldType.Integer);
            locator.addParameter("Country", DataFieldType.Integer, "CountryId");
            locator.addFields("Name");
            locator.addSearchFields("Name");
            locator.addResultFields("Id", "Name");
            locator.addListVisibleFields("Name");
            var orders = def.table();
            orders.setName("Orders");
            profile = orders.addDetail("Profile", "Id", "OrderId");
            profile.setOneToOne(true);
            lines = orders.addDetail("Lines", "Id", "OrderId");
            for (var table : def.getTables()) {
                table.addInteger("CountryId").setLookupSource(lookup.name());
                table.addInt64("CustomerId").setLocator(locator.name());
                table.addJoin("CustomerId", "Customer", "C").addString("Name");
            }
            lines.addInteger("DestinationId").setLookupSource(lookup.name());
            source = new Source(def);
            page = new ItemPage();
            page.context().bindDataSource(def, source, source);
            page.bind();
            root = page.context().topTableUiInfo();
            one = root.oneToOneList().getFirst();
            grid = page.getDetailInfo("Lines").grid();
            stage = new Stage();
            stage.setScene(new Scene(page, 850, 700));
            stage.show();
            return null;
        });
    }
    /** Closes the page before releasing the borrowed work tables. */
    @AfterEach
    void close() throws Exception {
        onFx(() -> {
            if (page != null) {
                page.close();
            }
            if (stage != null) {
                stage.close();
            }
            if (source != null) {
                source.close();
            }
            return null;
        });
    }
    /** Finds the generated lookup. */
    private ComboBox<?> combo(UiTableInfo info) {
        return assertInstanceOf(ComboBox.class, info.fieldList().getFirst().control());
    }
    /** Finds the generated locator search field. */
    private TextField editor(UiTableInfo info) {
        var box = assertInstanceOf(LocatorBox.class, info.fieldList().get(1).control());
        return assertInstanceOf(TextField.class, box.getChildren().getFirst());
    }
    /** Starts a reload through the actual context menu. */
    private void beginReload(ComboBox<?> cbo) {
        cbo.fireEvent(new ContextMenuEvent(ContextMenuEvent.CONTEXT_MENU_REQUESTED, 1, 1, 1, 1, false, null));
        ReferenceContextMenuTest.item(cbo, ReferenceMenuActionType.Reload).fire();
        cbo.getContextMenu().hide();
        assertNotNull(requested);
    }

    //  ● Lookups
    /** A OneToOne reload replaces the list on JavaFX without writing the work key. */
    @Test
    void reloadsOneToOne() throws Exception {
        var cbo = onFx(() -> {
            assertEquals("Orders.CountryId", combo(root).getValue().toString());
            var target = combo(one);
            assertEquals("Profile.CountryId", target.getValue().toString());
            target.valueProperty().addListener((sender, previous, value) -> assertTrue(Platform.isFxApplicationThread()));
            beginReload(target);
            assertSame(profile.findColumnField("CountryId"), requested);
            return target;
        });
        reload.complete(choices("Updated"));
        onFx(() -> {
            assertEquals("Updated", cbo.getValue().toString());
            assertEquals(1, one.table().currentRow().get("CountryId"));
            assertEquals("Orders.CountryId", combo(root).getValue().toString());
            cbo.getSelectionModel().selectLast();
            assertEquals(2, one.table().currentRow().get("CountryId"));
            return null;
        });
    }
    /** Reload is per field even when two columns have the same lookup name. */
    @Test
    void reloadsOnlyRequestedColumn() throws Exception {
        onFx(() -> {
            var cbo = EditableGridTest.editor(grid, 0, ComboBox.class);
            assertEquals("Lines.CountryId", cbo.getValue().toString());
            beginReload(cbo);
            assertSame(lines.findColumnField("CountryId"), requested);
            return null;
        });
        reload.complete(choices("Updated"));
        onFx(() -> {
            assertNull(grid.getEditingCell());
            assertEquals("Updated", EditableGridTest.editor(grid, 0, ComboBox.class).getValue().toString());
            grid.edit(-1, null);
            assertEquals("Lines.DestinationId", EditableGridTest.editor(grid, 2, ComboBox.class).getValue().toString());
            assertEquals(1, grid.getItems().getFirst().get("CountryId"));
            return null;
        });
    }
    /** A new row with the same key cannot receive the previous row's reload. */
    @Test
    void ignoresRowSwitch() throws Exception {
        onFx(() -> {
            beginReload(combo(root));
            root.table().setCurrentRow(root.table().rows().getLast());
            return null;
        });
        reload.complete(choices("Obsolete"));
        onFx(() -> {
            assertEquals("Orders.CountryId", combo(root).getValue().toString());
            return null;
        });
    }
    /** Removing the original work row invalidates its outstanding command. */
    @Test
    void ignoresRemovedRow() throws Exception {
        onFx(() -> {
            beginReload(combo(root));
            assertTrue(root.table().currentRow().remove());
            return null;
        });
        reload.complete(choices("Obsolete"));
        onFx(() -> {
            assertEquals("Orders.CountryId", combo(root).getValue().toString());
            return null;
        });
    }
    /** A hidden page cannot consume the old result even if the row is still current. */
    @Test
    void ignoresHiddenPage() throws Exception {
        onFx(() -> {
            beginReload(combo(root));
            page.setVisible(false);
            return null;
        });
        reload.complete(choices("Obsolete"));
        onFx(() -> {
            assertEquals("Orders.CountryId", combo(root).getValue().toString());
            return null;
        });
    }
    /** A local selection made while the provider is loading wins over the older request. */
    @Test
    void ignoresChangedKey() throws Exception {
        onFx(() -> {
            beginReload(combo(root));
            combo(root).getSelectionModel().selectLast();
            return null;
        });
        reload.complete(choices("Obsolete"));
        onFx(() -> {
            assertEquals(2, root.table().currentRow().get("CountryId"));
            assertEquals("Orders.CountryId", combo(root).getItems().getFirst().toString());
            return null;
        });
    }
    /** A page lock takes precedence over an outstanding reload. */
    @Test
    void ignoresLockedTarget() throws Exception {
        onFx(() -> {
            beginReload(combo(root));
            page.setReadOnly(true);
            return null;
        });
        reload.complete(choices("Obsolete"));
        onFx(() -> {
            assertEquals("Orders.CountryId", combo(root).getValue().toString());
            return null;
        });
    }
    /** Closing one binding invalidates its command while the page remains active. */
    @Test
    void ignoresDetachedBinding() throws Exception {
        var cbo = onFx(() -> {
            var target = combo(root);
            beginReload(target);
            page.itemBinder().clear();
            return target;
        });
        reload.complete(choices("Obsolete"));
        onFx(() -> {
            assertEquals("Orders.CountryId", cbo.getValue().toString());
            return null;
        });
    }
    /** A cancelled grid command cannot finish a later edit of the same column. */
    @Test
    void ignoresRecycledCell() throws Exception {
        onFx(() -> {
            beginReload(EditableGridTest.editor(grid, 0, ComboBox.class));
            grid.edit(-1, null);
            EditableGridTest.editor(grid, 0, ComboBox.class);
            return null;
        });
        reload.complete(choices("Obsolete"));
        onFx(() -> {
            assertNotNull(grid.getEditingCell());
            assertSame(grid.getColumns().getFirst(), grid.getEditingCell().getTableColumn());
            return null;
        });
    }

    //  ● Locators
    /** Waits for the remote source to receive the query before the test changes its context or replies. */
    private void startSearch(TextField edt) throws Exception {
        onFx(() -> {
            edt.setText("Sel?");
            return null;
        });
        awaitFx(() -> request != null, "Remote locator request");
    }
    /** Starts editing only after the window can give focus to the grid editor. */
    private void startGridSearch() throws Exception {
        awaitFx(stage::isFocused, "Remote locator window focus");
        var edt = onFx(() -> EditableGridTest.editor(grid, 1, TextField.class));
        awaitFx(edt::isFocused, "Remote locator editor focus");
        startSearch(edt);
    }
    /** Verifies the request before completing it from outside JavaFX. */
    private void completeSearch(TableDef table) throws Exception {
        onFx(() -> {
            assertSame(table.findColumnField("CustomerId"), requested);
            assertEquals("Name", request.searchField());
            assertEquals("Sel", request.searchTerm());
            assertEquals(Map.of("Country", 1), request.context().parameters());
            assertEquals(1, request.context().params().get("country"));
            assertSame(source.getTable(table.name()).currentRow(), request.context().params().get("Row"));
            return null;
        });
        var result = match();
        search.complete(result);
        onFx(() -> {
            assertNull(result.table());
            var row = source.getTable(table.name()).currentRow();
            assertEquals(20L, row.get("CustomerId"));
            assertEquals("Selected", row.get("C__Name"));
            return null;
        });
    }
    /** The generated master locator uses the provider without local registration. */
    @Test
    void searchesMaster() throws Exception {
        startSearch(onFx(() -> editor(root)));
        completeSearch(def.table());
    }
    /** The OneToOne locator passes the child row and field. */
    @Test
    void searchesOneToOne() throws Exception {
        startSearch(onFx(() -> editor(one)));
        completeSearch(profile);
    }
    /** Filters a remote result locally and keeps its borrowed work view intact until selection. */
    @Test
    void filtersRemoteGridResult() throws Exception {
        var settings = tripous.desktop.fx.Ui.settings();
        boolean previous = settings.showLocatorGridFilterPanel();
        try {
            settings.setShowLocatorGridFilterPanel(true);
            startGridSearch();
            var result = match();
            result.table().loadRow(21, "Selection");
            result.setStatus(LocatorResultStatus.MultipleResults);
            search.complete(result);
            awaitFx(() -> Window.getWindows().stream().anyMatch(window ->
                    window instanceof Popup popup && popup.getOwnerWindow() == stage), "Remote choices");
            onFx(() -> {
                var popup = Window.getWindows().stream().filter(Popup.class::isInstance).map(Popup.class::cast)
                        .filter(item -> item.getOwnerWindow() == stage).findFirst().orElseThrow();
                var choices = (TableView<?>) popup.getContent().getFirst();
                var original = result.view().current();
                GridLocatorCellTest.filter(choices, 0, "*ion", KeyCode.ENTER);
                assertEquals(1, choices.getItems().size());
                assertEquals(2, result.view().count());
                assertSame(original, result.view().current());
                assertTrue(choices.getSelectionModel().isEmpty());
                choices.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER,
                        false, false, false, false));
                assertTrue(popup.isShowing());
                assertNotNull(result.table());
                choices.getSelectionModel().clearAndSelect(0);
                choices.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER,
                        false, false, false, false));
                assertEquals(1, searchCount);
                assertEquals(21L, source.getTable(lines.name()).currentRow().get("CustomerId"));
                assertNull(result.table());
                return null;
            });
        } finally {
            settings.setShowLocatorGridFilterPanel(previous);
        }
    }
    /** Projected grid search uses the reference field and the projected source column. */
    @Test
    void searchesGrid() throws Exception {
        startGridSearch();
        completeSearch(lines);
    }
    /** Changing an input on the same row invalidates an outstanding selection. */
    @Test
    void discardsChangedParameter() throws Exception {
        startSearch(onFx(() -> editor(root)));
        var row = onFx(() -> {
            var current = source.getTable(def.table().name()).currentRow();
            current.set("CountryId", 2);
            assertEquals(Map.of("Country", 1), request.context().parameters());
            return current;
        });
        var result = match();
        search.complete(result);
        onFx(() -> {
            assertNull(result.table());
            assertEquals(10L, row.get("CustomerId"));
            return null;
        });
    }
    /** A late OneToOne match cannot update a hidden editor or its work row. */
    @Test
    void discardsHiddenSearch() throws Exception {
        startSearch(onFx(() -> editor(one)));
        onFx(() -> {
            assertNotNull(request);
            page.setVisible(false);
            return null;
        });
        var result = match();
        search.complete(result);
        onFx(() -> {
            assertNull(result.table());
            assertEquals(10L, one.table().currentRow().get("CustomerId"));
            return null;
        });
    }
    /** Results arriving after grid disposal are closed without changing the original row. */
    @Test
    void discardsLateSearch() throws Exception {
        startGridSearch();
        var row = onFx(() -> {
            assertNotNull(request);
            page.close();
            return source.getTable("Lines").currentRow();
        });
        var result = match();
        search.complete(result);
        onFx(() -> {
            assertNull(result.table());
            assertEquals(10L, row.get("CustomerId"));
            return null;
        });
    }
}
