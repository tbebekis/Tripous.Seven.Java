/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import javafx.scene.Scene;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tripous.data.DataColumn;
import tripous.data.DataFieldType;
import tripous.data.DataMode;
import tripous.data.DataRegistry;
import tripous.data.DataRow;
import tripous.data.DataTableEvent;
import tripous.data.FieldDef;
import tripous.data.FieldFlags;
import tripous.data.LocatorDef;
import tripous.data.LocatorRequest;
import tripous.data.LocatorResult;
import tripous.data.LocatorResultStatus;
import tripous.data.MemTable;
import tripous.data.ModuleDef;
import tripous.desktop.fx.ItemBinder;
import tripous.desktop.fx.ItemPage;
import tripous.desktop.fx.LocatorBox;
import tripous.desktop.fx.ReferenceMenuActionType;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises mapped locator display and key selection against real JavaFX work views. */
class LocatorBindingTest extends FxTest {
    private final ModuleDef def = new ModuleDef();
    private final List<LocatorRequest> requests = new ArrayList<>();
    private final CompletableFuture<LocatorResult> pending = new CompletableFuture<>();
    private LocatorDef locator;
    private FieldDef field;
    private UiItemDetailsTest.Source source;
    private MemTable tbl;
    private DataRow first;
    private DataRow second;
    private ItemBinder binder;
    private LocatorBox box;
    private Stage stage;

    //  ● Fixture
    /** Defines a snapshot, a joined column and one source-only display field. */
    @BeforeEach
    void open() throws Exception {
        onFx(() -> {
            locator = DataRegistry.addLocator("Customers" + UUID.randomUUID());
            locator.add("Id", DataFieldType.Integer);
            locator.addFields("Name", "Code", "Note");
            locator.addSearchFields("Name");
            locator.addResultFields("Name", "Code", "Note");
            var table = def.table();
            table.setName("Orders");
            field = table.addInt64("CustomerId").setLocator(locator.name().toLowerCase(java.util.Locale.ROOT));
            table.addString("CustomerName").setSnapshotOf("C.Name").setFlags(FieldFlags.Hidden);
            var join = table.addJoin("CustomerId", "Customer", "C");
            join.addString("Name");
            join.addString("Code");
            source = new UiItemDetailsTest.Source(def);
            tbl = source.getTable("Orders");
            tbl.addColumn(new DataColumn<>("CustomerId", Long.class));
            tbl.addColumn(new DataColumn<>("CustomerName", String.class));
            tbl.addColumn(new DataColumn<>("C__Code", String.class));
            tbl.addColumn(new DataColumn<>("Other", String.class));
            first = tbl.loadRow(15L, "First", "A", "One");
            second = tbl.loadRow(15L, "Second", "B", "Two");
            binder = new ItemBinder(tbl.dataView());
            box = new LocatorBox();
            box.setRemoteSearchAsync(request -> {
                requests.add(request);
                return pending;
            });
            stage = new Stage();
            stage.setScene(new Scene(box, 600, 45));
            stage.show();
            return null;
        });
    }
    /** Releases only this test's view and registry entry. */
    @AfterEach
    void close() throws Exception {
        onFx(() -> {
            binder.close();
            box.close();
            stage.close();
            source.close();
            DataRegistry.locators().remove(locator);
            return null;
        });
    }
    /** Returns the requested display field in result order. */
    private TextField editor(int index) {
        return (TextField) box.getChildren().get(index);
    }
    /** Supplies a key whose numeric type differs from the destination. */
    private LocatorResult match() {
        var tblMatch = new MemTable("Customer");
        tblMatch.addColumn(new DataColumn<>("Id", Integer.class));
        tblMatch.addColumn(new DataColumn<>("Name", String.class));
        tblMatch.addColumn(new DataColumn<>("Code", String.class));
        tblMatch.addColumn(new DataColumn<>("Note", String.class));
        tblMatch.loadRow(20, "Selected?", "X", "Extra");
        var result = new LocatorResult();
        result.setTable(tblMatch);
        result.setStatus(LocatorResultStatus.SingleResult);
        return result;
    }
    /** Begins a query through the actual editor and verifies its row context. */
    private void search() throws Exception {
        onFx(() -> {
            binder.bind(box, field);
            editor(0).setText("Sel?");
            return null;
        });
        onFx(() -> {
            assertEquals(1, requests.size());
            assertSame(first, requests.getFirst().context().params().get("Row"));
            return null;
        });
    }

    //  ● Display
    /** Independent edits and batch notifications update the mapped fields without a key change. */
    @Test
    void followsMappedColumns() throws Exception {
        onFx(() -> {
            binder.bind(box, field);
            assertSame(locator, box.locatorDef());
            var binding = binder.fieldBindings().getFirst();
            assertSame(locator, binding.locatorDef());
            assertSame(box, binding.control());
            assertNull(binding.lookupSource());
            var plan = binding.locatorMapPlan();
            assertEquals("CustomerId", plan.referenceField());
            assertFalse(plan.items().isEmpty());
            plan.items().clear();
            assertFalse(binding.locatorMapPlan().items().isEmpty());
            assertEquals(15L, box.keyValue());
            assertEquals("First", editor(0).getText());
            assertEquals("A", editor(1).getText());
            editor(0).setText("draft");
            first.set("Other", "Changed");
            second.set("CustomerName", "Different");
            assertEquals("draft", editor(0).getText());
            first.set("CustomerName", "New?");
            assertEquals("New?", editor(0).getText());
            tbl.beginBatch();
            try {
                first.set("C__Code", "Updated");
            } finally {
                tbl.endBatch();
            }
            assertEquals("Updated", editor(1).getText());
            tbl.dataView().last();
            assertEquals("Different", editor(0).getText());
            assertEquals("B", editor(1).getText());
            tbl.dataView().setRowFilter("CustomerId = 99");
            assertNull(box.keyValue());
            assertEquals("", editor(0).getText());
            assertTrue(box.isDisabled());
            return null;
        });
        onFx(() -> {
            assertTrue(requests.isEmpty());
            return null;
        });
    }
    /** Keeps result-only fields until a new work row is displayed. */
    @Test
    void mapsSelection() throws Exception {
        search();
        pending.complete(match());
        onFx(() -> {
            assertEquals(20L, first.get("CustomerId"));
            assertEquals("Selected?", first.get("CustomerName"));
            assertEquals("X", first.get("C__Code"));
            assertEquals(20L, box.keyValue());
            assertEquals("Extra", editor(2).getText());
            tbl.dataView().last();
            assertEquals("", editor(2).getText());
            assertEquals("Second", editor(0).getText());
            return null;
        });
    }
    /** Changing the key can filter out the edited row before its snapshots are posted. */
    @Test
    void displaysSuccessorAfterFilter() throws Exception {
        onFx(() -> {
            tbl.dataView().setRowFilter("CustomerId = 15");
            return null;
        });
        search();
        pending.complete(match());
        onFx(() -> {
            assertSame(second, tbl.currentRow());
            assertEquals("Selected?", first.get("CustomerName"));
            assertEquals("X", first.get("C__Code"));
            assertEquals("Second", second.get("CustomerName"));
            assertEquals(15L, box.keyValue());
            assertEquals("Second", editor(0).getText());
            assertEquals("B", editor(1).getText());
            assertEquals("", editor(2).getText());
            return null;
        });
    }
    /** A nested key replacement must not receive the rejected customer's snapshots. */
    @Test
    void skipsSupersededSelection() throws Exception {
        search();
        onFx(() -> {
            tbl.addTableListener(event -> {
                if (event.kind() == DataTableEvent.Kind.ColumnChanged && Long.valueOf(20).equals(event.newValue())) {
                    first.set("CustomerId", 15L);
                }
            });
            return null;
        });
        pending.complete(match());
        onFx(() -> {
            assertEquals(15L, box.keyValue());
            assertEquals("First", editor(0).getText());
            assertEquals("A", first.get("C__Code"));
            return null;
        });
    }

    //  ● Lifetime and policy
    /** Clearing the binder detaches both directions and rejects an outstanding result. */
    @Test
    void detachesOnClear() throws Exception {
        search();
        onFx(() -> {
            binder.clear();
            assertNull(box.contextRowProvider());
            first.set("CustomerName", "After");
            assertEquals("Sel?", editor(0).getText());
            return null;
        });
        var result = match();
        pending.complete(result);
        onFx(() -> {
            assertNull(result.table());
            assertEquals(15L, first.get("CustomerId"));
            binder.bind(box, field);
            assertEquals("After", editor(0).getText());
            assertEquals(1, binder.bindings().size());
            return null;
        });
    }
    /** A null key clears eligible mapped fields, even if the source carries display text. */
    @Test
    void clearsOptionalReference() throws Exception {
        search();
        var result = match();
        result.table().currentRow().set("Id", null);
        pending.complete(result);
        onFx(() -> {
            assertNull(box.keyValue());
            assertNull(first.get("CustomerId"));
            assertNull(first.get("CustomerName"));
            assertNull(first.get("C__Code"));
            assertEquals("", editor(0).getText());
            assertEquals("", editor(2).getText());
            return null;
        });
    }
    /** A required reference retains its key and display when the selection has no key. */
    @Test
    void rejectsEmptyRequiredReference() throws Exception {
        field.setFlags(FieldFlags.Required);
        search();
        var result = match();
        result.table().currentRow().set("Id", null);
        pending.complete(result);
        onFx(() -> {
            assertEquals(15L, first.get("CustomerId"));
            assertEquals(15L, box.keyValue());
            assertEquals("First", editor(0).getText());
            assertEquals("A", first.get("C__Code"));
            return null;
        });
    }
    /** Validates required keys and restores the caller's control after read-only bindings. */
    @Test
    void honorsFieldRestrictions() throws Exception {
        onFx(() -> {
            first.set("CustomerId", null);
            binder.bind(box, field.setFlags(FieldFlags.Required));
            assertFalse(binder.applyPendingEdits());
            first.set("CustomerId", 15L);
            assertTrue(binder.applyPendingEdits());
            binder.clear();
            for (var flag : List.of(FieldFlags.ReadOnlyUI, FieldFlags.ReadOnly)) {
                binder.bind(box, field.setFlags(flag));
                assertTrue(box.isReadOnly());
                assertFalse(editor(0).isEditable());
                binder.clear();
                assertFalse(box.isReadOnly());
            }
            return null;
        });
    }
    /** The menu button clears mapped fields and rechecks the locator mask before writing. */
    @Test
    void clearsFromButton() throws Exception {
        onFx(() -> {
            try (var page = new ItemPage()) {
                page.context().bindDataSource(def, source);
                page.bind();
                var info = page.context().topTableUiInfo().fieldList().getFirst();
                var generated = assertInstanceOf(LocatorBox.class, info.control());
                var btnMenu = generated.menuButton();
                btnMenu.fire();
                assertFalse(btnMenu.getContextMenu().isShowing());
                stage.getScene().setRoot(page);
                page.applyCss();
                page.layout();
                btnMenu.fire();
                assertFalse(ReferenceContextMenuTest.item(btnMenu, ReferenceMenuActionType.Reload).isVisible());
                var clear = ReferenceContextMenuTest.item(btnMenu, ReferenceMenuActionType.Clear);
                locator.setAllowedActions(tripous.data.LocatorActions.none());
                clear.fire();
                assertEquals(15L, first.get("CustomerId"));
                btnMenu.getContextMenu().hide();
                locator.setAllowedActions(tripous.data.LocatorActions.all());
                btnMenu.fire();
                ReferenceContextMenuTest.item(btnMenu, ReferenceMenuActionType.Clear).fire();
                assertNull(first.get("CustomerId"));
                assertNull(first.get("CustomerName"));
                assertNull(first.get("C__Code"));
                assertNull(generated.keyValue());
                assertEquals("Second", second.get("CustomerName"));
            }
            return null;
        });
    }
    /** The generated item page applies both its temporary lock and the module mode. */
    @Test
    void generatesLocatorEditor() throws Exception {
        onFx(() -> {
            field.setFlags(FieldFlags.ReadOnlyEdit);
            try (var page = new ItemPage()) {
                page.context().bindDataSource(def, source);
                page.bind();
                var info = page.context().topTableUiInfo().fieldList().getFirst();
                var generated = assertInstanceOf(LocatorBox.class, info.control());
                assertSame(tbl.dataView(), generated.contextRowProvider());
                assertTrue(generated.isReadOnly());
                source.changeMode(DataMode.Insert);
                page.refresh();
                assertFalse(generated.isReadOnly());
                page.setReadOnly(true);
                assertTrue(generated.isReadOnly());
                page.setReadOnly(false);
                assertFalse(generated.isReadOnly());
                page.close();
                assertNull(generated.contextRowProvider());
            }
            return null;
        });
    }
}
