/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;

import javafx.scene.Scene;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import tripous.desktop.fx.AppForm;
import tripous.desktop.fx.AppFormPagerHandler;
import tripous.desktop.fx.FormContext;
import tripous.desktop.fx.FormDisplayMode;

import static org.junit.jupiter.api.Assertions.*;

/** Tests workspace behavior with real JavaFX tabs and form lifecycle callbacks. */
public class AppFormPagerHandlerTest extends FxTest {
    //  ● Private methods
    /** Requests a distinct opening using the same form class. */
    private static FormContext context(String id) {
        return FormContext.create(Probe.class, FormDisplayMode.Dialog).setFormId(id);
    }
    /** Opens a test form through the public workspace API. */
    private static Probe open(AppFormPagerHandler handler, String id) {
        return (Probe) handler.showAppForm(context(id));
    }

    //  ● Openings
    /** Reuses the existing instance before checking the limit, including during startup. */
    @Test
    void selectsByIdAtCapacity() throws Exception {
        onFx(() -> {
            var pager = new TabPane();
            var handler = new AppFormPagerHandler(pager);
            assertSame(pager, handler.pager());
            assertEquals(-1, handler.maxAllowedTabPages());
            assertThrows(IllegalArgumentException.class, () -> handler.setMaxAllowedTabPages(0));
            assertThrows(IllegalArgumentException.class, () -> handler.setMaxAllowedTabPages(-2));
            handler.setMaxAllowedTabPages(2);
            var pending = new CompletableFuture<Void>();
            var first = handler.showAppForm(context("Orders").setOptions(pending));
            var other = open(handler, "Other");
            try {
                assertEquals(FormDisplayMode.TabItem, first.context().displayMode());
                assertTrue(other.isSelectedForm());
                var duplicate = context("ORDERS");
                assertSame(first, handler.showAppForm(duplicate));
                assertNull(duplicate.form());
                assertTrue(first.isSelectedForm());
                assertSame(first.parentTabPage(), handler.findTabItem("orders"));
                assertSame(first, handler.findAppForm("Orders"));
                assertThrows(IllegalStateException.class, () -> open(handler, "Third"));
                assertEquals(2, pager.getTabs().size());
                pending.complete(null);
                handler.closeForm("missing");
                other.protect();
                handler.closeForm("OTHER");
                assertTrue(other.isDisposed());
                assertNull(handler.findTabItem("other"));
            } finally {
                first.closeForm();
                other.closeForm();
            }
            return null;
        });
    }
    /** A nested request from the setup hook also sees the original opening. */
    @Test
    void findsTheOpeningDuringSetup() throws Exception {
        onFx(() -> {
            var handler = new AppFormPagerHandler(new TabPane());
            handler.setMaxAllowedTabPages(1);
            var request = context("Nested");
            request.setOptions((Runnable) () ->
                    assertSame(request.form(), handler.showAppForm(context("nested"))));
            var form = handler.showAppForm(request);
            assertEquals(1, handler.pager().getTabs().size());
            assertTrue(form.closeForm());
            return null;
        });
    }
    /** Failed construction and failed startup do not leave a tab or reserve the identifier. */
    @Test
    void releasesFailedOpenings() throws Exception {
        onFx(() -> {
            var handler = new AppFormPagerHandler(new TabPane());
            handler.setMaxAllowedTabPages(1);
            assertThrows(IllegalStateException.class, () -> handler.showAppForm(
                    FormContext.create("MissingPagerForm", FormDisplayMode.TabItem)));
            assertThrows(CompletionException.class, () -> handler.showAppForm(
                    context("A").setOptions(CompletableFuture.failedFuture(new IllegalStateException()))));
            assertTrue(handler.pager().getTabs().isEmpty());
            var pending = new CompletableFuture<Void>();
            var form = handler.showAppForm(context("A").setOptions(pending));
            pending.completeExceptionally(new IllegalArgumentException());
            assertTrue(form.isDisposed());
            assertNull(handler.findAppForm("A"));
            assertTrue(handler.pager().getTabs().isEmpty());
            assertTrue(open(handler, "A").closeForm());
            return null;
        });
    }

    //  ● Header actions
    /** The clicked tab determines direction, independently of selection and original ordering. */
    @Test
    void followsCurrentOrderAndMenuSettings() throws Exception {
        onFx(() -> {
            var pager = new TabPane();
            var handler = new AppFormPagerHandler(pager);
            assertFalse(handler.canUserReorderTabs());
            handler.setCanUserReorderTabs(true);
            assertEquals(TabPane.TabDragPolicy.REORDER, pager.getTabDragPolicy());
            handler.setCanUserReorderTabs(false);
            assertEquals(TabPane.TabDragPolicy.FIXED, pager.getTabDragPolicy());
            var anchor = open(handler, "A");
            var tab = anchor.parentTabPage();
            assertNull(tab.getContextMenu());
            handler.setTabHeaderContextMenuVisible(true);
            var left = open(handler, "B");
            var right = open(handler, "C");
            var stage = new Stage();
            try {
                stage.setScene(new Scene(pager, 480, 250));
                stage.show();
                var menu = tab.getContextMenu();
                menu.show(pager, stage.getX(), stage.getY());
                assertTrue(menu.getItems().get(3).isDisable());
                menu.hide();
                pager.getTabs().remove(tab);
                pager.getTabs().add(1, tab);
                right.setAsSelectedForm();
                menu.show(pager, stage.getX(), stage.getY());
                assertFalse(menu.getItems().get(3).isDisable());
                menu.hide();
                menu.getItems().get(3).fire();
                assertTrue(left.isDisposed());
                assertFalse(right.isDisposed());
                menu.getItems().get(4).fire();
                assertTrue(right.isDisposed());
                assertFalse(anchor.isDisposed());
                handler.setTabHeaderContextMenuVisible(false);
                assertNull(tab.getContextMenu());
                handler.setTabHeaderContextMenuVisible(true);
                tab.getContextMenu().getItems().getFirst().fire();
                assertTrue(anchor.isDisposed());
            } finally {
                stage.close();
                anchor.closeForm();
                left.closeForm();
                right.closeForm();
            }
            return null;
        });
    }
    /** A veto stops the batch without rolling back earlier closures or touching protected forms. */
    @Test
    void stopsOnVetoAndSkipsProtectedTabs() throws Exception {
        onFx(() -> {
            var handler = new AppFormPagerHandler(new TabPane());
            handler.setTabHeaderContextMenuVisible(true);
            var first = open(handler, "First");
            var pinned = open(handler, "Pinned");
            pinned.protect();
            var veto = open(handler, "Veto");
            veto.allow = false;
            var last = open(handler, "Last");
            var foreign = new Tab("Other");
            handler.pager().getTabs().add(foreign);
            try {
                last.parentTabPage().getContextMenu().getItems().get(2).fire();
                assertTrue(first.isDisposed());
                assertEquals(0, pinned.checks);
                assertEquals(1, veto.checks);
                assertEquals(0, last.checks);
                veto.allow = true;
                last.parentTabPage().getContextMenu().getItems().get(1).fire();
                assertTrue(veto.isDisposed());
                assertFalse(last.isDisposed());
                assertFalse(pinned.isDisposed());
                assertSame(handler.pager(), foreign.getTabPane());
            } finally {
                veto.allow = true;
                for (var form : new Probe[]{ first, pinned, veto, last }) {
                    form.closeForm();
                }
            }
            return null;
        });
    }
    /** Sends middle presses to the native skin of an unselected tab. */
    @Test
    void middleClickChecksOncePerAttempt() throws Exception {
        onFx(() -> {
            var pager = new TabPane();
            var handler = new AppFormPagerHandler(pager);
            var first = open(handler, "First");
            var second = open(handler, "Second");
            var stage = new Stage();
            try {
                stage.setScene(new Scene(pager, 480, 250));
                stage.show();
                var header = pager.lookupAll(".tab").stream()
                        .filter(node -> !node.getPseudoClassStates().contains(
                                javafx.css.PseudoClass.getPseudoClass("selected"))).findFirst().orElseThrow();
                assertTrue(second.isSelectedForm());
                for (boolean allow : new boolean[]{ false, true }) {
                    first.allow = allow;
                    header.fireEvent(new MouseEvent(MouseEvent.MOUSE_PRESSED, 0, 0, 0, 0, MouseButton.MIDDLE,
                            1, false, false, false, false, false, true, false, false, false, true, null));
                    assertEquals(allow, first.isDisposed());
                }
                assertEquals(2, first.checks);
                assertEquals(0, second.checks);
            } finally {
                first.allow = true;
                first.closeForm();
                second.closeForm();
                stage.close();
            }
            return null;
        });
    }

    /** Test form with controllable startup and close permission. */
    public static class Probe extends AppForm {
        private boolean allow = true;
        private int checks;

        //  ● Construction
        /** Creates a form for TypeStore. */
        public Probe() {
        }

        //  ● Lifecycle
        /** Runs an optional callback before the normal host attachment. */
        @Override
        protected void setup() {
            if (context().options() instanceof Runnable callback) {
                callback.run();
            }
        }
        /** Supplies the optional startup gate. */
        @Override
        protected CompletionStage<Void> start() {
            return context().options() instanceof CompletionStage<?> gate
                    ? gate.thenApply(ignored -> null) : super.start();
        }
        /** Prevents user closure while retaining programmatic closure. */
        void protect() {
            setClosableByUser(false);
        }
        /** Counts close checks including vetoes. */
        @Override
        public boolean canCloseForm() {
            checks++;
            return allow;
        }
    }
}
