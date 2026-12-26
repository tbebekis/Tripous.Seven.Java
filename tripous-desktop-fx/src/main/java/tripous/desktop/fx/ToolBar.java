/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletionStage;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

import javafx.beans.InvalidationListener;
import javafx.beans.value.ChangeListener;
import javafx.collections.ObservableList;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.geometry.Dimension2D;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.Separator;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.text.Text;
import tripous.CommandDef;

/** Builds and arranges controls in a native JavaFX toolbar on the application thread. */
public class ToolBar {
    private static final Dimension2D iconSize = new Dimension2D(24, 24);
    private static final String stylesheet = ToolBar.class.getResource("themes/toolbar.css").toExternalForm();
    private javafx.scene.control.ToolBar panel;
    private final EventHandler<MouseEvent> trackTooltip = this::trackDisabledButton;
    private final InvalidationListener resetTooltip = property -> clearTooltip();
    private ButtonBase hoveredButton;
    private Tooltip activeTooltip;

    //  ● Panel attachment
    /** Applies toolbar styling and tracks disabled buttons on the current panel. */
    private void attachPanel(javafx.scene.control.ToolBar value) {
        panel = value;
        if (panel != null) {
            panel.getStylesheets().add(stylesheet);
            panel.addEventFilter(MouseEvent.MOUSE_MOVED, trackTooltip);
            panel.addEventFilter(MouseEvent.MOUSE_EXITED, trackTooltip);
        }
    }
    /** Releases the previous panel and cancels any pending tooltip. */
    private void detachPanel() {
        clearTooltip();
        if (panel != null) {
            panel.getStylesheets().remove(stylesheet);
            panel.removeEventFilter(MouseEvent.MOUSE_MOVED, trackTooltip);
            panel.removeEventFilter(MouseEvent.MOUSE_EXITED, trackTooltip);
        }
    }

    //  ● Disabled button tooltips
    /** JavaFX picks the containing layout instead of a disabled button. */
    private void trackDisabledButton(MouseEvent event) {
        if (event.getEventType() != MouseEvent.MOUSE_MOVED) {
            clearTooltip();
            return;
        }
        for (var item : panel.getItems()) {
            if (item instanceof ButtonBase btn && btn.getParent() == event.getTarget()
                    && btn.isDisabled() && btn.isVisible() && btn.getTooltip() != null
                    && btn.contains(btn.sceneToLocal(event.getSceneX(), event.getSceneY()))) {
                if (hoveredButton != btn) {
                    clearTooltip();
                    hoveredButton = btn;
                    activeTooltip = btn.getTooltip();
                    btn.disabledProperty().addListener(resetTooltip);
                    btn.visibleProperty().addListener(resetTooltip);
                    btn.parentProperty().addListener(resetTooltip);
                    btn.tooltipProperty().addListener(resetTooltip);
                    if (panel.getTooltip() != null) {
                        Tooltip.uninstall(panel, panel.getTooltip());
                    }
                    Tooltip.install(panel, activeTooltip);
                }
                return;
            }
        }
        clearTooltip();
    }
    /** Removes the temporary installation without touching the button's own tooltip. */
    private void clearTooltip() {
        if (hoveredButton != null) {
            hoveredButton.disabledProperty().removeListener(resetTooltip);
            hoveredButton.visibleProperty().removeListener(resetTooltip);
            hoveredButton.parentProperty().removeListener(resetTooltip);
            hoveredButton.tooltipProperty().removeListener(resetTooltip);
            Tooltip.uninstall(panel, activeTooltip);
            if (panel.getTooltip() != null) {
                Tooltip.install(panel, panel.getTooltip());
            }
            hoveredButton = null;
            activeTooltip = null;
        }
    }

    //  ● Internal helpers
    /** Requires an attached panel before changing its contents. */
    private ObservableList<Node> items() {
        if (panel == null) {
            throw new IllegalStateException("No toolbar panel is attached.");
        }
        return panel.getItems();
    }
    /** Adds one item and returns it for further configuration. */
    private <T extends Node> T insert(T item) {
        items().add(item);
        return item;
    }
    /** Validates both items before removing either and locates the pivot after removal. */
    private void move(Node pivot, Node item, boolean after) {
        Objects.requireNonNull(pivot, "pivot");
        Objects.requireNonNull(item, "item");
        var list = items();
        if (pivot == item || !list.contains(pivot) || !list.contains(item)) {
            throw new IllegalArgumentException("Expected two distinct items in this toolbar.");
        }
        list.remove(item);
        list.add(list.indexOf(pivot) + (after ? 1 : 0), item);
    }

    //  ● Construction
    /** Creates a toolbar with a new native panel. */
    public ToolBar() {
        this(new javafx.scene.control.ToolBar());
    }
    /** Uses an existing native panel without clearing its items. */
    public ToolBar(javafx.scene.control.ToolBar panel) {
        attachPanel(panel);
    }

    //  ● Customization
    /** Uses the tooltip as the accessible name and as a caption when the icon is missing. */
    protected void setupButton(ButtonBase btn, String imageFileName, String toolTipText) {
        if (!btn.getStyleClass().contains("tripous-tool-button")) {
            btn.getStyleClass().add("tripous-tool-button");
        }
        btn.setGraphic(JavaFxAssets.findImage(imageFileName, iconSize));
        if (toolTipText != null && !toolTipText.isBlank()) {
            if (btn.getGraphic() == null) {
                btn.setText(toolTipText);
            }
            btn.setAccessibleText(toolTipText);
            btn.setTooltip(new Tooltip(toolTipText));
        }
    }
    /** Clears the previous panel before detaching it. */
    protected void panelChanging() {
        removeAll();
    }
    /** Called after attaching or detaching a panel. */
    protected void panelChanged() {
    }
    /** Called before the panel is cleared. */
    protected void removingAll() {
    }
    /** Called after the panel is cleared. */
    protected void removedAll() {
    }

    //  ● Panel
    /** Returns the native toolbar hosting the items. */
    public javafx.scene.control.ToolBar panel() {
        return panel;
    }
    /** Changes the panel or detaches it when null. */
    public void setPanel(javafx.scene.control.ToolBar value) {
        if (panel != value) {
            panelChanging();
            detachPanel();
            attachPanel(value);
            panelChanged();
        }
    }
    /** The native toolbar is also the layout container in JavaFX. */
    public javafx.scene.control.ToolBar container() {
        return panel;
    }
    /** Returns whether the toolbar is visible. */
    public boolean isVisible() {
        return container().isVisible();
    }
    /** Hides the toolbar without reserving layout space or restores it. */
    public void setVisible(boolean value) {
        container().setManaged(value);
        container().setVisible(value);
    }
    /** Clears all items of an attached toolbar. */
    public void removeAll() {
        if (panel != null) {
            removingAll();
            panel.getItems().clear();
            removedAll();
        }
    }

    //  ● Buttons
    /** Adds a blank button. */
    public Button addButton() {
        return addButton(null);
    }
    /** Adds an icon button. */
    public Button addButton(String imageFileName) {
        return addButton(imageFileName, null);
    }
    /** Adds a button without an action. */
    public Button addButton(String imageFileName, String toolTipText) {
        return addButton(imageFileName, toolTipText, (EventHandler<ActionEvent>) null);
    }
    /** Adds a button with access to the action event. */
    public Button addButton(String imageFileName, String toolTipText, EventHandler<ActionEvent> handler) {
        var btn = new Button();
        setupButton(btn, imageFileName, toolTipText);
        btn.setOnAction(handler);
        return insert(btn);
    }
    /** Adds a synchronous action. */
    public Button addButton(String imageFileName, String toolTipText, Runnable action) {
        return addButton(imageFileName, toolTipText, action == null ? null : event -> action.run());
    }
    /** Adds an asynchronous action and observes its completion. */
    public Button addButton(String imageFileName, String toolTipText, Supplier<? extends CompletionStage<?>> action) {
        return addButton(imageFileName, toolTipText,
                action == null ? null : event -> DesktopExceptionHandler.observe(action.get()));
    }
    /** Adds a blank drop-down button. */
    public Button addDropDownButton() {
        return addDropDownButton(null);
    }
    /** Adds a drop-down button with an icon. */
    public Button addDropDownButton(String imageFileName) {
        return addDropDownButton(imageFileName, null);
    }
    /** Adds a drop-down button without an initial menu. */
    public Button addDropDownButton(String imageFileName, String toolTipText) {
        return addDropDownButton(imageFileName, toolTipText, null);
    }
    /** Adds a drop-down button with optional icon, title and menu. */
    public Button addDropDownButton(String imageFileName, String toolTipText, ContextMenu menu) {
        return addDropDownButton(imageFileName, toolTipText, menu, null);
    }
    /** Checks permission once for each primary or context-menu request. */
    public Button addDropDownButton(String imageFileName, String toolTipText, ContextMenu menu,
                                    Predicate<ContextMenu> onOpening) {
        var btn = addButton(imageFileName, toolTipText);
        btn.setContextMenu(menu);
        btn.setOnAction(event -> {
            var current = btn.getContextMenu();
            if (current != null && (onOpening == null || onOpening.test(current))) {
                current.show(btn, Side.BOTTOM, 0, 0);
            }
        });
        btn.addEventFilter(ContextMenuEvent.CONTEXT_MENU_REQUESTED, event -> {
            var current = btn.getContextMenu();
            if (current != null && onOpening != null && !onOpening.test(current)) {
                event.consume();
            }
        });
        return btn;
    }
    /** Adds a blank toggle. */
    public ToggleButton addToggleButton() {
        return addToggleButton(null);
    }
    /** Adds an icon toggle. */
    public ToggleButton addToggleButton(String imageFileName) {
        return addToggleButton(imageFileName, null);
    }
    /** Adds a toggle without a listener. */
    public ToggleButton addToggleButton(String imageFileName, String toolTipText) {
        return addToggleButton(imageFileName, toolTipText, (Runnable) null);
    }
    /** Runs the action whenever selection changes, including programmatic changes. */
    public ToggleButton addToggleButton(String imageFileName, String toolTipText, Runnable action) {
        return addToggleButton(imageFileName, toolTipText,
                action == null ? null : (property, before, after) -> action.run());
    }
    /** Adds a toggle with a listener for old and new selection values. */
    public ToggleButton addToggleButton(String imageFileName, String toolTipText, ChangeListener<Boolean> listener) {
        var btn = new ToggleButton();
        setupButton(btn, imageFileName, toolTipText);
        if (listener != null) {
            btn.selectedProperty().addListener(listener);
        }
        return insert(btn);
    }

    //  ● Other items
    /** Adds an unnamed separator. */
    public Separator addSeparator() {
        return addSeparator(null);
    }
    /** Adds a separator with an optional JavaFX ID. */
    public Separator addSeparator(String name) {
        var separator = new Separator();
        if (name != null && !name.isBlank()) {
            separator.setId(name);
        }
        return insert(separator);
    }
    /** Adds an empty editor. */
    public TextField addTextBox() {
        return addTextBox(null);
    }
    /** Adds an editor with its default width. */
    public TextField addTextBox(String text) {
        return addTextBox(text, Double.NaN);
    }
    /** Adds an editor with optional initial text and preferred width. */
    public TextField addTextBox(String text, double width) {
        var edtText = new TextField();
        if (text != null && !text.isBlank()) {
            edtText.setText(text);
        }
        if (!Double.isNaN(width)) {
            edtText.setPrefWidth(width);
        }
        return insert(edtText);
    }
    /** Adds an empty text node. */
    public Text addTextBlock() {
        return addTextBlock(null);
    }
    /** Adds a text node. */
    public Text addTextBlock(String text) {
        return insert(new Text(text));
    }
    /** Adds an empty label. */
    public Label addLabel() {
        return addLabel(null);
    }
    /** Adds a label. */
    public Label addLabel(String text) {
        return insert(new Label(text));
    }
    /** Adds an empty combo box. */
    public <T> ComboBox<T> addComboBox() {
        return addComboBox(null);
    }
    /** Selects the first available item. */
    public <T> ComboBox<T> addComboBox(Iterable<T> source) {
        return addComboBox(source, 0);
    }
    /** Selects the requested item when present. */
    public <T> ComboBox<T> addComboBox(Iterable<T> source, int index) {
        return addComboBox(source, index, Double.NaN);
    }
    /** Populates a combo box and optionally sets its preferred width. */
    public <T> ComboBox<T> addComboBox(Iterable<T> source, int index, double width) {
        var cboItems = new ComboBox<T>();
        if (source instanceof ObservableList<T> values) {
            cboItems.setItems(values);
        } else if (source != null) {
            source.forEach(cboItems.getItems()::add);
        }
        if (!Double.isNaN(width)) {
            cboItems.setPrefWidth(width);
        }
        if (index >= 0 && index < cboItems.getItems().size()) {
            cboItems.getSelectionModel().select(index);
        }
        return insert(cboItems);
    }
    /** Adds an empty check box. */
    public CheckBox addCheckBox() {
        return addCheckBox(null);
    }
    /** Adds an unchecked box. */
    public CheckBox addCheckBox(String text) {
        return addCheckBox(text, null);
    }
    /** Adds a check box with optional initial selection. */
    public CheckBox addCheckBox(String text, Boolean checked) {
        var chOption = new CheckBox(text);
        chOption.setSelected(Boolean.TRUE.equals(checked));
        return insert(chOption);
    }

    //  ● Commands
    /** Dispatches by name after the host checks current availability. */
    public ButtonBase add(CommandDef definition, Predicate<String> canExecute,
                          Function<String, ? extends CompletionStage<?>> execute) {
        Objects.requireNonNull(definition, "definition");
        Objects.requireNonNull(canExecute, "canExecute");
        Objects.requireNonNull(execute, "execute");
        Runnable action = () -> {
            String name = definition.name();
            if (canExecute.test(name)) {
                DesktopExceptionHandler.observe(execute.apply(name));
            }
        };
        ButtonBase btn = definition.isToggle()
                ? addToggleButton(definition.imageFileName(), definition.title(), action)
                : addButton(definition.imageFileName(), definition.title(), action);
        btn.setUserData(definition);
        return btn;
    }
    /** Adds the supplied definitions in order without filtering or expanding them. */
    public void addRange(Iterable<? extends CommandDef> definitions, Predicate<String> canExecute,
                         Function<String, ? extends CompletionStage<?>> execute) {
        for (var definition : definitions) {
            add(definition, canExecute, execute);
        }
    }

    //  ● Arrangement
    /** Moves an existing item immediately after the pivot. */
    public void placeControlAfter(Node pivot, Node item) {
        move(pivot, item, true);
    }
    /** Moves an existing item immediately before the pivot. */
    public void placeControlBefore(Node pivot, Node item) {
        move(pivot, item, false);
    }
    /** Moves a separator immediately after the pivot. */
    public void placeSeparatorAfter(Node pivot, Separator separator) {
        placeControlAfter(pivot, separator);
    }
    /** Moves a separator immediately before the pivot. */
    public void placeSeparatorBefore(Node pivot, Separator separator) {
        placeControlBefore(pivot, separator);
    }
    /** Returns a snapshot of push and toggle buttons in display order. */
    public List<ButtonBase> getButtons() {
        return items().stream().filter(item -> item instanceof Button || item instanceof ToggleButton)
                .map(ButtonBase.class::cast).toList();
    }
    /** Returns a snapshot of all items in display order. */
    public List<Node> getControls() {
        return List.copyOf(items());
    }
}
