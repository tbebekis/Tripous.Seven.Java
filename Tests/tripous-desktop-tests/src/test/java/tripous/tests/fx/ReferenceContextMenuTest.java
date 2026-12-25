/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.nio.file.Path;
import java.util.EnumSet;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

import javafx.scene.Scene;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Control;
import javafx.scene.control.MenuItem;
import javafx.scene.input.ContextMenuEvent;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.TypeStore;
import tripous.data.DataColumn;
import tripous.data.DataRegistry;
import tripous.data.DataRow;
import tripous.data.Db;
import tripous.data.DbConnectionInfo;
import tripous.data.DbSchemas;
import tripous.data.FieldDef;
import tripous.data.FieldFlags;
import tripous.data.LocatorActions;
import tripous.data.LocatorDef;
import tripous.data.LookupDef;
import tripous.data.MemTable;
import tripous.data.ModuleDef;
import tripous.data.SqlStore;
import tripous.desktop.fx.FormDef;
import tripous.desktop.fx.GridCellEditEvent;
import tripous.desktop.fx.ItemPage;
import tripous.desktop.fx.ReferenceContextMenu;
import tripous.desktop.fx.ReferenceMenuActionType;
import tripous.desktop.fx.ReferenceMenuCommandContext;
import tripous.desktop.fx.TripousDesktopException;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises real reference menu gestures against a private SQLite lookup. */
class ReferenceContextMenuTest extends FxTest {
    /** Custom menu used to check the form factory. */
    public static final class CountryMenu extends ReferenceContextMenu {
        //  ● Construction
        /** Marks the actual menu created by the registered factory. */
        public CountryMenu() {
            menu().setId("Countries");
            menu().setUserData(this);
        }
    }

    private final DbConnectionInfo connection = new DbConnectionInfo();
    private final ModuleDef def = new ModuleDef();
    private SqlStore store;
    private LookupDef lookup;
    private FieldDef field;
    private UiItemDetailsTest.Source source;
    private ItemPage page;
    private Stage stage;
    private MemTable tbl;
    private DataRow first;
    private DataRow second;
    private ComboBox<?> cbo;

    //  ● Fixture
    /** Defines the same lookup on a form and a detail grid. */
    @BeforeEach
    void prepare(@TempDir Path directory) throws Exception {
        connection.setName("Menu." + UUID.randomUUID());
        connection.setConnectionString("Database=" + directory.resolve("reference.db"));
        Db.connections().add(connection);
        store = new SqlStore(connection);
        store.execSql("create table Country (Id integer primary key, Name text, Code text)");
        store.execSql("insert into Country values (10,'Greece','GR'),(20,'Italy','IT')");
        lookup = DataRegistry.addLookup("MenuLookup" + UUID.randomUUID()).setConnectionName(connection.name())
                .setTableName("Country").setUseNullItem(false);
        var root = def.table();
        root.setName("Orders");
        field = root.addInteger("CountryId").setLookupSource(lookup.name());
        root.addString("Code").setSnapshotOf("Country.Code").setFlags(FieldFlags.Hidden);
        var lines = root.addDetail("Lines", "Id", "OrderId");
        lines.addInteger("CountryId").setLookupSource(lookup.name());
        lines.addString("Code").setSnapshotOf("Country.Code");
        source = new UiItemDetailsTest.Source(def);
        for (var table : def.getTables()) {
            tbl = source.getTable(table.name());
            tbl.addColumn(new DataColumn<>("CountryId", Integer.class));
            tbl.addColumn(new DataColumn<>("Code", String.class));
            tbl.loadRow(10, "Old");
            tbl.loadRow(20, "Other");
        }
        tbl = source.getTable("Orders");
        first = tbl.rows().getFirst();
        second = tbl.rows().getLast();
    }
    /** Binds the generated controls and opens the scene. */
    private void open() throws Exception {
        onFx(() -> {
            TypeStore.register(CountryMenu.class);
            page = new ItemPage();
            page.setFormDef(new FormDef().setReferenceMenuClassName(CountryMenu.class.getName()));
            page.context().bindDataSource(def, source);
            page.bind();
            stage = new Stage();
            stage.setScene(new Scene(page, 850, 600));
            stage.show();
            cbo = assertInstanceOf(ComboBox.class, page.context().topTableUiInfo().fieldList().getFirst().control());
            return null;
        });
    }
    /** Removes the work tables and private database registration. */
    @AfterEach
    void close() throws Exception {
        try {
            onFx(() -> {
                if (page != null) {
                    page.close();
                }
                if (stage != null) {
                    stage.close();
                }
                source.close();
                return null;
            });
        } finally {
            DataRegistry.lookups().remove(lookup);
            Db.connections().remove(connection.name());
            DbSchemas.remove(connection.name());
        }
    }
    /** Sends the JavaFX context gesture used for a secondary click. */
    private static void request(ComboBox<?> cbo) {
        cbo.fireEvent(new ContextMenuEvent(ContextMenuEvent.CONTEXT_MENU_REQUESTED, 1, 1, 1, 1, false, null));
    }
    /** Finds the command independently of the current UI language. */
    static MenuItem item(Control caller, ReferenceMenuActionType action) {
        var menu = caller.getContextMenu();
        assertNotNull(menu);
        assertTrue(menu.isShowing());
        return menu.getItems().stream().filter(entry -> entry.getUserData() == action).findFirst().orElseThrow();
    }

    //  ● Form commands
    /** Distinguishes repeat initialization from use after disposal. */
    @Test
    void initializesOnce() throws Exception {
        open();
        onFx(() -> {
            var menu = assertInstanceOf(CountryMenu.class, cbo.getContextMenu().getUserData());
            var binding = page.itemBinder().fieldBindings().getFirst();
            assertSame(menu, binding.referenceContextMenu());
            assertThrows(TripousDesktopException.class, () -> menu.initialize(page, binding));
            assertSame(menu.menu(), cbo.getContextMenu());
            page.close();
            assertNull(binding.referenceContextMenu());
            assertThrows(IllegalStateException.class, () -> menu.initialize(page, binding));
            return null;
        });
    }
    /** Reload changes labels without replacing stored keys or snapshots. Clear removes both. */
    @Test
    void reloadsAndClears() throws Exception {
        open();
        onFx(() -> {
            assertEquals("Countries", cbo.getContextMenu().getId());
            assertEquals("Greece", cbo.getValue().toString());
            store.execSql("update Country set Name='Hellas' where Id=10");
            request(cbo);
            assertFalse(item(cbo, ReferenceMenuActionType.View).isVisible());
            assertTrue(item(cbo, ReferenceMenuActionType.Add).isDisable());
            item(cbo, ReferenceMenuActionType.Reload).fire();
            assertEquals("Hellas", cbo.getValue().toString());
            assertEquals(10, first.get("CountryId"));
            assertEquals("Old", first.get("Code"));
            cbo.getContextMenu().hide();
            request(cbo);
            item(cbo, ReferenceMenuActionType.Clear).fire();
            assertNull(first.get("CountryId"));
            assertNull(first.get("Code"));
            assertNull(cbo.getValue());
            return null;
        });
    }
    /** Stale actions cannot change a different row or outlive the binding. */
    @Test
    void rechecksTarget() throws Exception {
        open();
        onFx(() -> {
            request(cbo);
            var clear = item(cbo, ReferenceMenuActionType.Clear);
            tbl.setCurrentRow(second);
            clear.fire();
            assertEquals(20, second.get("CountryId"));
            cbo.getContextMenu().hide();
            request(cbo);
            page.setReadOnly(true);
            clear.fire();
            assertEquals(20, second.get("CountryId"));
            page.close();
            assertNull(cbo.getContextMenu());
            clear.fire();
            assertEquals(20, second.get("CountryId"));
            return null;
        });
    }
    /** The business requirement blocks a clear even on a nullable storage column. */
    @Test
    void protectsRequiredField() throws Exception {
        field.setFlags(FieldFlags.Required);
        open();
        onFx(() -> {
            request(cbo);
            var clear = item(cbo, ReferenceMenuActionType.Clear);
            assertTrue(clear.isDisable());
            clear.fire();
            assertEquals(10, first.get("CountryId"));
            return null;
        });
    }
    /** Only granted locator actions appear. Clearing uses the Edit permission. */
    @Test
    void respectsActionMask() {
        var locator = new LocatorDef();
        locator.setAllowedActions(EnumSet.of(LocatorActions.View));
        assertTrue(ReferenceMenuCommandContext.isAllowed(locator, ReferenceMenuActionType.View));
        assertFalse(ReferenceMenuCommandContext.isAllowed(locator, ReferenceMenuActionType.Clear));
        locator.setAllowedActions(LocatorActions.all());
        assertTrue(ReferenceMenuCommandContext.isAllowed(locator, ReferenceMenuActionType.Clear));
        assertFalse(ReferenceMenuCommandContext.isAllowed(locator, ReferenceMenuActionType.Reload));
    }

    /** The default factory supplies distinct menus and a custom asynchronous host can reject stale results. */
    @Test
    void checksDelayedCommand() throws Exception {
        onFx(() -> {
            var form = new FormDef();
            assertNotSame(form.createReferenceContextMenu(), form.createReferenceContextMenu());
            var pending = new CompletableFuture<Void>();
            var calls = new java.util.ArrayList<ReferenceMenuCommandContext>();
            page = new ItemPage() {
                /** Delays the command to simulate a dialog. */
                @Override
                public CompletionStage<?> execute(ReferenceMenuCommandContext command) {
                    calls.add(command);
                    return pending;
                }
            };
            page.context().bindDataSource(def, source);
            page.bind();
            stage = new Stage();
            stage.setScene(new Scene(page, 850, 600));
            stage.show();
            cbo = assertInstanceOf(ComboBox.class, page.context().topTableUiInfo().fieldList().getFirst().control());
            request(cbo);
            var clear = item(cbo, ReferenceMenuActionType.Clear);
            clear.fire();
            clear.fire();
            assertEquals(1, calls.size());
            var command = calls.getFirst();
            assertSame(field, command.field());
            assertSame(first, command.row());
            assertSame(cbo, command.caller());
            assertTrue(command.isCurrent());
            first.set("CountryId", 20);
            assertFalse(command.isCurrent());
            pending.complete(null);
            assertEquals(20, first.get("CountryId"));
            return null;
        });
    }

    //  ● Detail commands
    /** Two columns borrowing the same lookup both see the refreshed list. */
    @Test
    void refreshesSharedSource() throws Exception {
        var lines = def.table().details().get("Lines");
        lines.addInteger("DestinationId").setLookupSource(lookup.name());
        var tblLines = source.getTable("Lines");
        tblLines.addColumn(new DataColumn<>("DestinationId", Integer.class));
        tblLines.rows().getFirst().set("DestinationId", 10);
        open();
        onFx(() -> {
            var grid = page.getDetailInfo("Lines").grid();
            var editor = EditableGridTest.editor(grid, 0, ComboBox.class);
            store.execSql("update Country set Name='Hellas' where Id=10");
            request(editor);
            item(editor, ReferenceMenuActionType.Reload).fire();
            editor = EditableGridTest.editor(grid, grid.getVisibleLeafColumns().size() - 1, ComboBox.class);
            assertEquals("Hellas", editor.getValue().toString());
            assertEquals(10, tblLines.rows().getFirst().get("DestinationId"));
            return null;
        });
    }
    /** Reload replaces cached choices. Clear works without a null item and respects a veto. */
    @Test
    void updatesDetailEditor() throws Exception {
        open();
        onFx(() -> {
            var grid = page.getDetailInfo("Lines").grid();
            var row = grid.getItems().getFirst();
            var editor = EditableGridTest.editor(grid, 0, ComboBox.class);
            store.execSql("update Country set Name='Hellas' where Id=10");
            request(editor);
            assertEquals("Countries", editor.getContextMenu().getId());
            item(editor, ReferenceMenuActionType.Reload).fire();
            assertNull(grid.getEditingCell());
            editor = EditableGridTest.editor(grid, 0, ComboBox.class);
            assertEquals("Hellas", editor.getValue().toString());
            assertEquals("Old", row.get("Code"));
            grid.addEventHandler(GridCellEditEvent.VALIDATING, event -> {
                if (event.value() == null && "Old".equals(row.get("Code"))) {
                    event.reject("Rejected");
                }
            });
            request(editor);
            item(editor, ReferenceMenuActionType.Clear).fire();
            assertEquals(10, row.get("CountryId"));
            assertNotNull(grid.getEditingCell());
            editor.getContextMenu().hide();
            row.set("Code", "GR");
            request(editor);
            item(editor, ReferenceMenuActionType.Clear).fire();
            assertNull(grid.getEditingCell());
            assertNull(row.get("CountryId"));
            assertNull(row.get("Code"));
            assertEquals(10, first.get("CountryId"));
            return null;
        });
    }
}
