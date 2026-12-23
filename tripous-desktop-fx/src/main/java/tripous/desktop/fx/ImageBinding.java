/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;

import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import tripous.data.DataColumn;
import tripous.data.DataView;

/** Displays image bytes or a local file from the current row. */
final class ImageBinding<T> extends FieldBinding<T> {
    private final ImageView view;

    //  ● Private methods
    /** Opens the stored bytes or a regular file, ignoring missing sources. */
    private static InputStream open(Object value) throws IOException {
        if (value instanceof byte[] bytes && bytes.length > 0) {
            return new ByteArrayInputStream(bytes);
        }
        if (value instanceof String text && !text.isBlank()) {
            Path path = Path.of(text);
            if (Files.isRegularFile(path)) {
                return Files.newInputStream(path);
            }
        }
        return null;
    }
    /** Decodes synchronously and clears the previous image on unreadable input. */
    private static Image load(Object value) {
        try (InputStream stream = open(value)) {
            if (stream == null) {
                return null;
            }
            Image image = new Image(stream);
            return image.isError() ? null : image;
        } catch (IOException | InvalidPathException exception) {
            return null;
        }
    }

    //  ● Construction
    /** Checks the storage type before subscribing to the view. */
    ImageBinding(ImageView view, DataView ds, DataColumn<T> col) {
        super(view, ds, col);
        if (col.type() != String.class && col.type() != byte[].class) {
            throw new IllegalArgumentException("Expected a file path or image bytes.");
        }
        this.view = view;
        initialize();
    }

    //  ● Display
    /** Keeps the image outside input validation and editor enablement. */
    @Override
    boolean isDisplayOnly() {
        return true;
    }
    /** Updates the image without changing the form's sizing or aspect ratio settings. */
    @Override
    void showValue(T value) {
        view.setImage(load(value));
    }

    //  ● Lifecycle
    /** The display-only view has no input listeners to remove. */
    @Override
    void detachControl() {
    }
}
