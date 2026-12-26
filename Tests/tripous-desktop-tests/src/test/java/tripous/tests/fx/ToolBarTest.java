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
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import javafx.collections.FXCollections;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.image.ImageView;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import javafx.util.Duration;
import org.junit.jupiter.api.Test;
import tripous.CommandDef;
import tripous.desktop.fx.ToolBar;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises toolbar controls and dispatch with the JavaFX toolkit. */
class ToolBarTest extends FxTest {
    //  ● Appearance
    /** Covers late additions, selection, text fallback and replacement of a native panel. */
    @Test
    void stylesToolbarButtons() throws Exception {
        onFx(() -> {
            var bar = new ToolBar();
            var panel = bar.panel();
            var scene = new Scene(panel, 600, 36);
            var btnOpen = bar.addButton("folder.png", "Open");
            var btnToggle = bar.addToggleButton("folder.png", "Pin");
            var btnMenu = bar.addDropDownButton("folder.png", "Options");
            var btnText = bar.addButton(null, "Missing image caption");
            scene.getRoot().applyCss();
            panel.layout();
            for (var btn : List.of(btnOpen, btnToggle, btnMenu)) {
                assertEquals(32, btn.getWidth());
                assertEquals(32, btn.getHeight());
                var icon = assertInstanceOf(ImageView.class, btn.getGraphic());
                assertEquals(24, icon.getFitWidth());
                assertEquals(24, icon.getFitHeight());
                assertEquals(Color.TRANSPARENT, btn.getBackground().getFills().getFirst().getFill());
            }
            assertTrue(btnText.getWidth() > 32);
            btnToggle.setSelected(true);
            panel.applyCss();
            assertNotEquals(Color.TRANSPARENT, btnToggle.getBackground().getFills().getFirst().getFill());

            var next = new javafx.scene.control.ToolBar();
            bar.setPanel(next);
            assertTrue(panel.getStylesheets().isEmpty());
            scene.setRoot(next);
            var btnNew = bar.addButton("folder.png");
            next.applyCss();
            next.layout();
            assertEquals(32, btnNew.getWidth());
            return null;
        });
    }

    //  ● Disabled tooltips
    /** Reproduces JavaFX picking the button's parent without moving the user's pointer. */
    private static void hover(ButtonBase btn) {
        var point = btn.localToScene(btn.getWidth() / 2, btn.getHeight() / 2);
        var screen = btn.localToScreen(btn.getWidth() / 2, btn.getHeight() / 2);
        btn.getParent().fireEvent(new MouseEvent(MouseEvent.MOUSE_MOVED, point.getX(), point.getY(),
                screen.getX(), screen.getY(), MouseButton.NONE, 0, false, false, false, false,
                false, false, false, false, false, false, null));
    }
    /** Checks native tooltip transitions, re-enabling, removal and panel replacement. */
    @Test
    void showsDisabledButtonTooltips() throws Exception {
        var stage = onFx(Stage::new);
        try {
            var bar = onFx(() -> {
                var toolbar = new ToolBar();
                toolbar.panel().setTooltip(new Tooltip("Tools"));
                toolbar.addButton("folder.png", "Open");
                toolbar.addToggleButton(null, "Pin");
                toolbar.addDropDownButton(null, "Options");
                for (var btn : toolbar.getButtons()) {
                    btn.setDisable(true);
                    btn.getTooltip().setShowDelay(Duration.millis(20));
                }
                stage.setScene(new Scene(toolbar.panel(), 420, 70));
                stage.show();
                return toolbar;
            });
            var buttons = onFx(bar::getButtons);
            for (var btn : buttons) {
                onFx(() -> {
                    hover(btn);
                    return null;
                });
                awaitFx(() -> btn.getTooltip().isShowing(), "Expected disabled button tooltip");
                onFx(() -> {
                    assertTrue(btn.isDisabled());
                    assertFalse(bar.panel().getTooltip().isShowing());
                    assertEquals(1, buttons.stream().filter(b -> b.getTooltip().isShowing()).count());
                    return null;
                });
            }
            onFx(() -> {
                var btn = buttons.getLast();
                btn.setDisable(false);
                assertFalse(btn.getTooltip().isShowing());
                hover(buttons.getFirst());
                return null;
            });
            awaitFx(() -> buttons.getFirst().getTooltip().isShowing(), "Expected Open tooltip");
            onFx(() -> {
                bar.panel().getItems().remove(buttons.getFirst());
                bar.panel().layout();
                assertFalse(buttons.getFirst().getTooltip().isShowing());
                hover(buttons.get(1));
                return null;
            });
            awaitFx(() -> buttons.get(1).getTooltip().isShowing(), "Expected Pin tooltip");
            onFx(() -> {
                bar.panel().fireEvent(new MouseEvent(MouseEvent.MOUSE_EXITED, 0, 0, 0, 0,
                        MouseButton.NONE, 0, false, false, false, false, false, false, false, false, false, false, null));
                assertFalse(buttons.get(1).getTooltip().isShowing());
                assertEquals("Tools", bar.panel().getTooltip().getText());
                hover(buttons.get(1));
                return null;
            });
            awaitFx(() -> buttons.get(1).getTooltip().isShowing(), "Expected Pin tooltip after re-entry");
            onFx(() -> {
                bar.setPanel(null);
                assertFalse(buttons.get(1).getTooltip().isShowing());
                return null;
            });
        } finally {
            onFx(() -> {
                stage.close();
                return null;
            });
        }
    }

    //  ● Controls
    /** Checks packaged icons, fallback text, initial values and the button subset. */
    @Test
    void createsNativeItems() throws Exception {
        onFx(() -> {
            var bar = new ToolBar();
            var btnOpen = bar.addButton("folder.png", "Open");
            var btnOther = bar.addButton("missing.png", "Other");
            assertNotNull(btnOpen.getGraphic());
            assertEquals("Open", btnOpen.getTooltip().getText());
            assertEquals("Open", btnOpen.getAccessibleText());
            assertNull(btnOther.getGraphic());
            assertEquals("Other", btnOther.getText());
            var edtSearch = bar.addTextBox("ABC", 120);
            assertEquals("ABC", edtSearch.getText());
            assertEquals(120, edtSearch.getPrefWidth());
            assertEquals("Search", bar.addLabel("Search").getText());
            assertEquals("Text", bar.addTextBlock("Text").getText());
            assertTrue(bar.addCheckBox("Active", true).isSelected());
            assertFalse(bar.addCheckBox().isSelected());
            var cboValues = bar.addComboBox(List.of(1, 2), 1, 90);
            assertEquals(2, cboValues.getValue());
            assertEquals(90, cboValues.getPrefWidth());
            assertEquals("one", bar.addComboBox(List.of("one", "two")).getValue());
            assertNull(bar.addComboBox(List.of(1), -1).getValue());
            var choices = FXCollections.observableArrayList("A");
            var cboLive = bar.addComboBox(choices);
            choices.add("B");
            assertEquals(List.of("A", "B"), cboLive.getItems());
            assertEquals(List.of(btnOpen, btnOther), bar.getButtons());
            assertEquals(bar.panel().getItems(), bar.getControls());
            return null;
        });
    }
    /** Verifies both directions, invalid moves and stable snapshots. */
    @Test
    void movesExistingItemsOnly() throws Exception {
        onFx(() -> {
            var bar = new ToolBar();
            var btnA = bar.addButton();
            var btnB = bar.addButton();
            var separator = bar.addSeparator("split");
            assertEquals("split", separator.getId());
            var original = bar.getControls();
            bar.placeControlAfter(btnB, btnA);
            assertEquals(List.of(btnB, btnA, separator), bar.getControls());
            bar.placeSeparatorBefore(btnB, separator);
            assertEquals(List.of(separator, btnB, btnA), bar.getControls());
            bar.placeControlBefore(btnB, btnA);
            bar.placeSeparatorAfter(btnB, separator);
            assertThrows(IllegalArgumentException.class, () -> bar.placeControlBefore(btnA, btnA));
            assertThrows(IllegalArgumentException.class, () -> bar.placeControlAfter(new Button(), btnA));
            assertThrows(IllegalArgumentException.class, () -> bar.placeControlBefore(btnA, new Button()));
            assertEquals(original, bar.getControls());
            return null;
        });
    }
    /** Checks the old panel's removal hooks, layout visibility and detachment. */
    @Test
    void replacesPanel() throws Exception {
        onFx(() -> {
            var events = new ArrayList<String>();
            var bar = new ToolBar() {
                //  ● Hooks
                /** Records the old panel size. */
                @Override
                protected void removingAll() {
                    events.add("before " + getControls().size());
                }
                /** Records the size after removal. */
                @Override
                protected void removedAll() {
                    events.add("after " + getControls().size());
                }
                /** Records the new panel. */
                @Override
                protected void panelChanged() {
                    events.add(panel() == null ? "detached" : "attached");
                }
            };
            var previous = bar.panel();
            bar.addButton();
            bar.setPanel(previous);
            var next = new javafx.scene.control.ToolBar(new Button());
            bar.setPanel(next);
            assertEquals(List.of("before 1", "after 0", "attached"), events);
            assertTrue(previous.getItems().isEmpty());
            assertEquals(1, bar.getControls().size());
            bar.setVisible(false);
            assertFalse(next.isManaged());
            assertFalse(bar.isVisible());
            bar.setVisible(true);
            assertTrue(next.isManaged());
            bar.setPanel(null);
            assertTrue(next.getItems().isEmpty());
            assertEquals("detached", events.getLast());
            assertThrows(IllegalStateException.class, () -> bar.addButton());
            return null;
        });
    }
    /** Exercises primary and context menu opening with a live owner. */
    @Test
    void checksMenuOpeningOncePerRequest() throws Exception {
        onFx(() -> {
            var stage = new Stage();
            var bar = new ToolBar();
            var menu = new ContextMenu(new MenuItem("Open"));
            var count = new AtomicInteger();
            var btnMenu = bar.addDropDownButton(null, "Menu", menu, value -> count.incrementAndGet() % 2 == 0);
            stage.setScene(new Scene(bar.panel(), 260, 70));
            try {
                stage.show();
                btnMenu.fire();
                assertFalse(menu.isShowing());
                btnMenu.fire();
                assertTrue(menu.isShowing());
                menu.hide();
                for (int i = 0; i < 2; i++) {
                    btnMenu.fireEvent(new ContextMenuEvent(ContextMenuEvent.CONTEXT_MENU_REQUESTED,
                            2, 2, stage.getX() + 2, stage.getY() + 2, false, null));
                    assertEquals(i == 1, menu.isShowing());
                }
                assertEquals(4, count.get());
            } finally {
                menu.hide();
                stage.close();
            }
            return null;
        });
    }

    //  ● Commands
    /** Tests availability at invocation and both sources of selection changes. */
    @Test
    void dispatchesByNameInDefinitionOrder() throws Exception {
        onFx(() -> {
            var bar = new ToolBar();
            var open = new CommandDef();
            open.setName("Open");
            var pin = new CommandDef().setToggle(true);
            pin.setName("Pin");
            var enabled = new AtomicBoolean();
            var calls = new ArrayList<String>();
            bar.addRange(List.of(open, pin), name -> enabled.get(), name -> {
                calls.add(name);
                return CompletableFuture.completedFuture(null);
            });
            var btnOpen = assertInstanceOf(Button.class, bar.getButtons().getFirst());
            var btnPin = assertInstanceOf(ToggleButton.class, bar.getButtons().getLast());
            assertSame(open, btnOpen.getUserData());
            assertSame(pin, btnPin.getUserData());
            btnOpen.fire();
            enabled.set(true);
            btnOpen.fire();
            btnPin.fire();
            btnPin.setSelected(false);
            enabled.set(false);
            btnPin.fire();
            assertEquals(List.of("Open", "Pin", "Pin"), calls);
            return null;
        });
    }
    /** Completes off thread and checks that the original failure reaches the FX handler. */
    @Test
    void observesAsyncButton() throws Exception {
        var received = new CompletableFuture<Throwable>();
        var operation = new CompletableFuture<Void>();
        var previous = onFx(() -> {
            var thread = Thread.currentThread();
            var handler = thread.getUncaughtExceptionHandler();
            thread.setUncaughtExceptionHandler((source, failure) -> received.complete(failure));
            return handler;
        });
        try {
            onFx(() -> {
                var bar = new ToolBar();
                bar.addButton(null, "Run", () -> operation).fire();
                return null;
            });
            var error = new IllegalStateException("async");
            operation.completeExceptionally(error);
            assertSame(error, received.get(5, TimeUnit.SECONDS));
        } finally {
            onFx(() -> {
                Thread.currentThread().setUncaughtExceptionHandler(previous);
                return null;
            });
        }
    }
}
