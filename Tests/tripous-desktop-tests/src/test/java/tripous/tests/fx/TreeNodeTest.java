/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import javafx.scene.Scene;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.image.ImageView;
import javafx.scene.text.FontWeight;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import tripous.desktop.fx.JavaFxAssets;
import tripous.desktop.fx.TreeNodeCell;
import tripous.desktop.fx.Ui;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises shared node factories and rendered JavaFX tree cells. */
class TreeNodeTest extends FxTest {
    //  ● Factories
    /** Both container factories use the small folder unless the caller specifies an icon. */
    @Test
    void containerIcons() throws Exception {
        onFx(() -> {
            var expected = JavaFxAssets.findImage16("folder16.png").getImage();
            assertSame(expected, assertInstanceOf(ImageView.class, Ui.createContainerNode("Sales").getGraphic()).getImage());
            var folder = Ui.createContainerNode("Orders", 42);
            assertSame(expected, assertInstanceOf(ImageView.class, folder.getGraphic()).getImage());
            var custom = Ui.createContainerNode("Archive", 43, "folder.png");
            assertSame(JavaFxAssets.findImage16("folder.png").getImage(),
                    assertInstanceOf(ImageView.class, custom.getGraphic()).getImage());
            assertNull(Ui.createContainerNode("Plain", 44, "").getGraphic());
            return null;
        });
    }
    /** Preserves typed values and shares image data without sharing graphic nodes. */
    @Test
    void createsTypedNodes() throws Exception {
        onFx(() -> {
            var value = new Object();
            var folder = Ui.createContainerNode("Sales", value);
            assertSame(value, folder.getValue());
            assertEquals("Sales", folder.caption());
            assertEquals(FontWeight.SEMI_BOLD, folder.fontWeight());
            assertEquals(5, folder.spacing());
            var leaf = Ui.createLeafNode("Orders");
            assertNull(leaf.getValue());
            assertEquals(FontWeight.NORMAL, leaf.fontWeight());
            var second = Ui.createLeafNode("Returns", 42);
            assertEquals(42, second.getValue());
            assertNotSame(leaf.getGraphic(), second.getGraphic());
            assertSame(((ImageView) leaf.getGraphic()).getImage(), ((ImageView) second.getGraphic()).getImage());
            assertNull(Ui.createLeafNode("Unknown", value, "missing.png").getGraphic());
            assertNull(Ui.createContainerNode("Plain", value, null).getGraphic());
            return null;
        });
    }

    //  ● Display
    /** Finds the rendered cell by node identity, independent of the value. */
    private static TreeNodeCell<?> cell(TreeView<Integer> tree, TreeItem<Integer> item) {
        tree.applyCss();
        tree.layout();
        for (var node : tree.lookupAll(".tree-cell")) {
            if (node instanceof TreeNodeCell<?> row && row.getTreeItem() == item) {
                return row;
            }
        }
        throw new AssertionError("Missing tree row");
    }
    /** Renders a valueless folder and checks that recycling clears custom CSS and graphics. */
    @Test
    void rendersAndReusesCells() throws Exception {
        onFx(() -> {
            var root = Ui.<Integer>createContainerNode("Customers");
            var child = Ui.createTreeNode("Invoices", FontWeight.BOLD, "item16.png", 15, 11);
            root.getChildren().add(child);
            root.setExpanded(true);
            var tree = new TreeView<>(root);
            tree.setCellFactory(view -> new TreeNodeCell<>());
            var stage = new Stage();
            stage.setScene(new Scene(tree, 320, 220));
            try {
                stage.show();
                assertEquals("Customers", cell(tree, root).getText());
                assertNotNull(cell(tree, root).getGraphic());
                var row = cell(tree, child);
                assertEquals("Invoices", row.getText());
                assertEquals(11, row.getGraphicTextGap());
                assertSame(child.getGraphic(), row.getGraphic());
                var plain = new TreeItem<>(15);
                root.getChildren().set(0, plain);
                var next = cell(tree, plain);
                assertEquals("15", next.getText());
                assertNull(next.getGraphic());
                assertEquals("", next.getStyle());
            } finally {
                stage.close();
            }
            return null;
        });
    }
}
