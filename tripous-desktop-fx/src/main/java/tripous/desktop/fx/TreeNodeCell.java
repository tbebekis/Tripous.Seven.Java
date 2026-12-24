/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.Objects;

import javafx.scene.control.TreeCell;

/** Renders Tripous tree nodes and ordinary tree items in the same JavaFX tree. */
public class TreeNodeCell<T> extends TreeCell<T> {
    //  ● Construction
    /** Creates a reusable cell for a TreeView cell factory. */
    public TreeNodeCell() {
    }

    //  ● Display
    /** Resets presentation when JavaFX reuses the cell for an empty row or a plain item. */
    @Override
    protected void updateItem(T item, boolean empty) {
        super.updateItem(item, empty);
        var node = empty ? null : getTreeItem();
        setGraphic(node == null ? null : node.getGraphic());
        if (node instanceof TreeNode<?> entry) {
            setText(entry.caption());
            setStyle("-fx-font-weight: " + entry.fontWeight().getWeight()
                    + "; -fx-graphic-text-gap: " + entry.spacing() + "px;");
        } else {
            setText(empty ? null : Objects.toString(item, null));
            setStyle("");
        }
    }
}
