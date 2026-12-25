/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.Objects;

import javafx.scene.control.TreeItem;
import javafx.scene.text.FontWeight;

/** A tree item whose caption and presentation are independent of its typed value. */
public class TreeNode<T> extends TreeItem<T> {
    private final String caption;
    private final FontWeight fontWeight;
    private final double spacing;

    //  ● Construction
    /** Shares the image data while giving each item its own JavaFX graphic. */
    public TreeNode(String caption, FontWeight fontWeight, String iconFile, T value, double spacing) {
        super(value);
        this.caption = Objects.requireNonNullElse(caption, "");
        this.fontWeight = Objects.requireNonNull(fontWeight, "fontWeight");
        this.spacing = spacing;
        setGraphic(JavaFxAssets.findImage16(iconFile));
    }

    //  ● Presentation
    /** Returns the displayed title, including for nodes without a value. */
    public String caption() {
        return caption;
    }
    /** Returns the requested caption weight. */
    public FontWeight fontWeight() {
        return fontWeight;
    }
    /** Returns the gap between the icon and the caption in logical pixels. */
    public double spacing() {
        return spacing;
    }
}
