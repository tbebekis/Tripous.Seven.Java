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
import java.util.concurrent.CompletableFuture;

import javafx.application.Platform;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextArea;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tripous.TypeStore;
import tripous.data.DataColumn;
import tripous.data.ItemFactBoxContext;
import tripous.data.JsonItemFactBox;
import tripous.data.ModuleDef;
import tripous.desktop.fx.FormDef;
import tripous.desktop.fx.IFactBoxDataSource;
import tripous.desktop.fx.ItemFactBoxControl;
import tripous.desktop.fx.ItemPage;
import tripous.desktop.fx.LogBox;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises delayed remote responses with deterministic JavaFX queue boundaries. */
public class RemoteFactBoxTest extends FxTest {
    private final ModuleDef def = new ModuleDef();
    private final List<Object> keys = new ArrayList<>();
    private final List<CompletableFuture<List<JsonItemFactBox>>> replies = new ArrayList<>();
    private Source source;
    private ItemPage page;

    /** Holds each response until the test releases it. */
    private class Source extends UiItemDetailsTest.Source implements IFactBoxDataSource {
        //  ● Construction
        /** Supplies two saved work rows. */
        Source(ModuleDef definition) {
            super(definition);
            var tbl = getTable("Orders");
            tbl.addColumn(new DataColumn<>("Id", Long.class));
            tbl.loadRow(11L);
            tbl.loadRow(22L);
        }

        //  ● Requests
        /** Records typed keys on the UI thread. */
        @Override
        public CompletableFuture<List<JsonItemFactBox>> loadFactBoxesAsync(Object rowId) {
            assertTrue(Platform.isFxApplicationThread());
            keys.add(rowId);
            var reply = new CompletableFuture<List<JsonItemFactBox>>();
            replies.add(reply);
            return reply;
        }
    }

    /** Distinguishes remote binding from ordinary resets. */
    public static class Renderer extends ItemFactBoxControl {
        //  ● Binding
        /** Clears the label when no packet is available. */
        @Override
        public void bindFactBox(ItemFactBoxContext context, Object data) {
            super.bindFactBox(context, data);
            setCenter(data == null ? null : new Label(data.toString()));
        }
        /** Confirms that packets are applied on JavaFX. */
        @Override
        public void bindRemoteFactBox(ItemFactBoxContext context, Object data) {
            assertTrue(Platform.isFxApplicationThread());
            bindFactBox(context, "remote-" + data);
        }
    }

    //  ● Fixtures
    /** Makes a decoded packet with an independent server title. */
    private static JsonItemFactBox packet(String name, String value) {
        var packet = new JsonItemFactBox();
        packet.setName(name);
        packet.setTitle("Server");
        packet.setData(value);
        return packet;
    }
    /** Flushes queued dispatch before completing the response outside JavaFX. */
    private void respond(int index, JsonItemFactBox... packets) throws Exception {
        onFx(() -> replies.get(index)).complete(List.of(packets));
    }
    /** Binds both module and form controls with no local provider available. */
    @BeforeEach
    void open() throws Exception {
        onFx(() -> {
            TypeStore.register(Renderer.class);
            def.table().setName("Orders");
            def.table().addInteger("Id");
            def.factBoxes().findOrAdd("Balance").setDesktopControlClassName(Renderer.class.getName());
            var form = new FormDef();
            form.factBoxes().findOrAdd("Notes").setDesktopControlClassName(Renderer.class.getName());
            source = new Source(def);
            page = new ItemPage();
            page.setFormDef(form);
            page.context().bindDataSource(def, source);
            page.bind();
            return null;
        });
    }
    /** Releases page listeners before the work tables. */
    @AfterEach
    void close() throws Exception {
        onFx(() -> {
            page.close();
            source.close();
            return null;
        });
    }

    //  ● Visibility and identity
    /** Reproduces D-0017 including copy before the page receives its refresh. */
    @Test
    void clearsHiddenContentAndLoadsOnlyOnReopen() throws Exception {
        onFx(() -> {
            assertTrue(keys.isEmpty());
            assertTrue(page.getFactBoxText().contains("Structure"));
            page.toggleFactBoxPane();
            return null;
        });
        respond(0, packet("BALANCE", "A"), packet("notes", "memo"));
        onFx(() -> {
            assertEquals(List.of(11L), keys);
            page.toggleFactBoxPane();
            assertTrue(page.getFactBoxText().contains("remote-A"));
            assertTrue(page.getFactBoxText().contains("remote-memo"));
            var copies = new ArrayList<String>();
            page.addCurrentRowChangedListener(args -> copies.add(page.getFactBoxText()));
            source.getTable("Orders").dataView().moveTo(1);
            assertEquals(List.of(""), copies);
            assertFalse(page.getFactBoxText().contains("remote-"));
            return null;
        });
        onFx(() -> {
            assertEquals(List.of(11L), keys);
            page.toggleFactBoxPane();
            var tabs = (TabPane) ((SplitPane) page.getCenter()).getItems().getLast();
            assertNull(((Renderer) tabs.getTabs().get(1).getContent()).data());
            return null;
        });
        respond(1, packet("Balance", "B"));
        onFx(() -> {
            assertEquals(List.of(11L, 22L), keys);
            assertTrue(page.getFactBoxText().contains("remote-B"));
            assertFalse(page.getFactBoxText().contains("remote-memo"));
            return null;
        });
    }
    /** A later refresh wins even when both requests target the same record. */
    @Test
    void ignoresOutOfOrderAndMissingPackets() throws Exception {
        onFx(() -> {
            page.toggleFactBoxPane();
            return null;
        });
        onFx(() -> {
            page.refresh();
            return null;
        });
        respond(1, packet("Balance", "latest"), packet("Balance", "duplicate"));
        respond(0, packet("Balance", "old"));
        onFx(() -> {
            assertTrue(page.getFactBoxText().contains("remote-latest"));
            assertFalse(page.getFactBoxText().contains("remote-old"));
            page.refresh();
            return null;
        });
        respond(2, packet("Unknown", "ignored"));
        assertFalse(onFx(page::getFactBoxText).contains("remote-"));
    }
    /** Skips superseded dispatches and ignores late replies while hidden or closed. */
    @Test
    void invalidatesPendingWork() throws Exception {
        onFx(() -> {
            page.toggleFactBoxPane();
            page.toggleFactBoxPane();
            page.toggleFactBoxPane();
            source.getTable("Orders").dataView().moveTo(1);
            return null;
        });
        onFx(() -> {
            assertEquals(List.of(22L), keys);
            page.toggleFactBoxPane();
            return null;
        });
        respond(0, packet("Notes", "hidden"));
        onFx(() -> {
            assertFalse(page.getFactBoxText().contains("remote-hidden"));
            page.toggleFactBoxPane();
            return null;
        });
        var renderer = onFx(() -> {
            var tabs = (TabPane) ((SplitPane) page.getCenter()).getItems().getLast();
            var control = (Renderer) tabs.getTabs().getLast().getContent();
            page.close();
            return control;
        });
        respond(1, packet("Notes", "closed"));
        assertNull(onFx(renderer::data));
    }
    /** A changed key invalidates the response even if the row object is reused. */
    @Test
    void checksKeyAndSkipsUnsavedRows() throws Exception {
        onFx(() -> {
            page.toggleFactBoxPane();
            return null;
        });
        onFx(() -> {
            page.currentRow().set("Id", 33L);
            return null;
        });
        respond(0, packet("Balance", "wrong"));
        onFx(() -> {
            assertFalse(page.getFactBoxText().contains("remote-wrong"));
            page.refresh();
            return null;
        });
        respond(1, packet("Balance", "saved"));
        onFx(() -> {
            assertTrue(page.getFactBoxText().contains("remote-saved"));
            var tbl = source.getTable("Orders");
            tbl.addRow(44L);
            tbl.dataView().moveTo(2);
            assertFalse(page.getFactBoxText().contains("remote-saved"));
            page.refresh();
            return null;
        });
        assertEquals(List.of(11L, 33L), onFx(() -> List.copyOf(keys)));
    }
    /** Rejects a previous record's response and clears the final deleted row. */
    @Test
    void skipsDeletedAndEmptyRows() throws Exception {
        onFx(() -> {
            page.toggleFactBoxPane();
            return null;
        });
        onFx(() -> {
            var tbl = source.getTable("Orders");
            tbl.deleteRow(page.currentRow());
            return null;
        });
        respond(1, packet("Balance", "second"));
        respond(0, packet("Balance", "deleted"));
        onFx(() -> {
            assertTrue(page.getFactBoxText().contains("remote-second"));
            source.getTable("Orders").deleteRow(page.currentRow());
            assertNull(page.currentRow());
            assertFalse(page.getFactBoxText().contains("remote-"));
            page.refresh();
            return null;
        });
        assertEquals(List.of(11L, 22L), onFx(() -> List.copyOf(keys)));
    }
    /** Logs only the active failure and allows a subsequent retry. */
    @Test
    void reportsOnlyCurrentErrors() throws Exception {
        var edtLog = onFx(() -> {
            var edt = new TextArea();
            LogBox.initialize(edt);
            page.toggleFactBoxPane();
            return edt;
        });
        try {
            onFx(() -> {
                page.refresh();
                return null;
            });
            onFx(() -> replies.get(0)).completeExceptionally(new IllegalStateException("obsolete"));
            onFx(() -> replies.get(1)).completeExceptionally(new IllegalStateException("current"));
            awaitFx(() -> edtLog.getText().contains("FactBox: current"), "FactBox error");
            onFx(() -> {
                assertFalse(edtLog.getText().contains("obsolete"));
                page.refresh();
                return null;
            });
            respond(2, packet("Notes", "retry"));
            assertTrue(onFx(page::getFactBoxText).contains("remote-retry"));
        } finally {
            onFx(() -> {
                LogBox.shutdown();
                return null;
            });
        }
    }
}
