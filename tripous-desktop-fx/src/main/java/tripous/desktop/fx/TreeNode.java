/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

import javafx.scene.control.TreeItem;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.text.FontWeight;
import tripous.TripousImages;

/** A tree item whose caption and presentation are independent of its typed value. */
public class TreeNode<T> extends TreeItem<T> {
    private static final ConcurrentHashMap<String, Image> icons = new ConcurrentHashMap<>();
    private final String caption;
    private final FontWeight fontWeight;
    private final double spacing;

    //  ● Images
    /** Loads only packaged icons and leaves missing names uncached. */
    private static Image loadIcon(String fileName) {
        try (var stream = TripousImages.open(fileName)) {
            return stream == null ? null : new Image(stream, 16, 16, true, true);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    //  ● Construction
    /** Shares the image data while giving each item its own JavaFX graphic. */
    public TreeNode(String caption, FontWeight fontWeight, String iconFile, T value, double spacing) {
        super(value);
        this.caption = Objects.requireNonNullElse(caption, "");
        this.fontWeight = Objects.requireNonNull(fontWeight, "fontWeight");
        this.spacing = spacing;
        if (iconFile != null && !iconFile.isBlank()) {
            var image = icons.computeIfAbsent(iconFile, TreeNode::loadIcon);
            if (image != null) {
                setGraphic(new ImageView(image));
            }
        }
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
