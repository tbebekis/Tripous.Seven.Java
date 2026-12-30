/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URL;
import java.util.Objects;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import javafx.geometry.Dimension2D;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import tripous.TripousImages;

/** Resolves packaged application assets and creates independent JavaFX image views. */
public final class JavaFxAssets {
    private static final String[] folders = {"Images32", "Images16", "Images", "Assets", "Binaries", "Files"};
    private static final String[] smallFolders = {"Images16", "Images32", "Images", "Assets", "Binaries", "Files"};
    private static final CopyOnWriteArrayList<Class<?>> anchors = new CopyOnWriteArrayList<>();
    private static final ConcurrentHashMap<String, Icon> smallIcons = new ConcurrentHashMap<>();
    private static final WeakHashMap<ImageView, Icon> themedViews = new WeakHashMap<>();
    private static boolean dark;

    /** A built-in pair or a single application image. */
    private record Icon(Image light, Image alternate) {
        //  ● Selection
        /** Application images remain unchanged in both palettes. */
        Image current() {
            return dark && alternate != null ? alternate : light;
        }
    }

    //  ● Loading
    /** Opens the resource when present. */
    private static InputStream open(URL url) {
        try {
            return url == null ? null : url.openStream();
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
    /** Pairs only the built-in resources. Application overrides retain their own artwork. */
    private static Icon loadIcon(String fileName, boolean small) {
        var shared = TripousImages.open(fileName);
        if (shared != null) {
            return new Icon(decode(shared), decode(TripousImages.open(fileName, true)));
        }
        var url = findUrl(small ? smallFolders : folders, fileName);
        var image = decode(open(url));
        if (image == null) {
            return null;
        }
        var alternate = url.equals(JavaFxAssets.class.getResource("/Images16/" + fileName))
                ? decode(JavaFxAssets.class.getResourceAsStream("/Images16/dark/" + fileName)) : null;
        return new Icon(image, alternate);
    }
    /** Decodes synchronously and closes the stream even on failure. */
    private static Image decode(InputStream stream) {
        if (stream == null) {
            return null;
        }
        try (stream) {
            var image = new Image(stream);
            return image.isError() ? null : image;
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
    /** Replaces the source only after a successful load. */
    private static boolean assign(ImageView view, Icon icon) {
        if (icon == null || icon.current() == null) {
            return false;
        }
        if (icon.alternate() != null) {
            themedViews.put(view, icon);
        } else {
            themedViews.remove(view);
        }
        view.setImage(icon.current());
        return true;
    }
    /** Refreshes live icon views without retaining closed forms or replacing custom images. */
    static void applyPalette(boolean useDark) {
        if (dark == useDark) {
            return;
        }
        dark = useDark;
        themedViews.forEach((view, icon) -> {
            if (!view.imageProperty().isBound() && (view.getImage() == icon.light() || view.getImage() == icon.alternate())) {
                view.setImage(icon.current());
            }
        });
    }

    //  ● Construction
    /** Prevents instantiation. */
    private JavaFxAssets() {
    }

    //  ● Resource lookup
    /** Registers an application or library class once at startup, in search order. */
    public static void register(Class<?> anchor) {
        if (anchors.addIfAbsent(Objects.requireNonNull(anchor, "anchor"))) {
            smallIcons.clear();
        }
    }
    /** Joins resource path components with a single slash at each boundary. */
    public static String combine(String basePath, String... parts) {
        if (basePath == null || basePath.isEmpty()) {
            return "";
        }
        int end = basePath.length();
        while (end > 0 && basePath.charAt(end - 1) == '/') {
            end--;
        }
        var result = new StringBuilder(basePath.substring(0, end));
        for (var part : parts) {
            if (part == null || part.isBlank()) {
                continue;
            }
            int start = 0;
            end = part.length();
            while (start < end && part.charAt(start) == '/') {
                start++;
            }
            while (end > start && part.charAt(end - 1) == '/') {
                end--;
            }
            if (start < end) {
                result.append('/').append(part, start, end);
            }
        }
        return result.isEmpty() ? "/" : result.toString();
    }
    /** Searches registered packages and then resource roots. A leading slash selects roots only. */
    public static URL findUrlByPath(String path) {
        if (path == null || path.isBlank() || path.endsWith("/") || path.contains("\\")
                || path.contains(":") || ("/" + path + "/").contains("/../")) {
            return null;
        }
        if (!path.startsWith("/")) {
            for (var anchor : anchors) {
                var url = anchor.getResource(path);
                if (url != null) {
                    return url;
                }
            }
            path = "/" + path;
        }
        for (var anchor : anchors) {
            var url = anchor.getResource(path);
            if (url != null) {
                return url;
            }
        }
        return JavaFxAssets.class.getResource(path);
    }
    /** Searches the supplied folders in order for a single file name. */
    public static URL findUrl(String[] searchFolders, String fileName) {
        if (fileName == null || fileName.isBlank() || fileName.contains("/") || fileName.contains("\\")
                || fileName.equals(".") || fileName.equals("..")) {
            return null;
        }
        for (var folder : searchFolders) {
            var url = findUrlByPath(combine(folder, fileName));
            if (url != null) {
                return url;
            }
        }
        return null;
    }
    /** Searches a specific resource folder. */
    public static URL findUrl(String folder, String fileName) {
        return findUrl(new String[]{folder}, fileName);
    }
    /** Searches the standard application folders, starting with Images32. */
    public static URL findUrl(String fileName) {
        return findUrl(folders, fileName);
    }
    /** Returns a fresh stream or null for a missing asset. The caller closes the stream. */
    public static InputStream findAsset(String fileName) {
        var stream = TripousImages.open(fileName);
        return stream != null ? stream : open(findUrl(fileName));
    }

    //  ● Image views
    /** Creates an empty view with the requested bounds, preserving the image aspect ratio. */
    public static ImageView createImage(ImageSizeType sizeType, Dimension2D size) {
        var bounds = switch (sizeType) {
            case Undefined -> null;
            case Icon16 -> new Dimension2D(16, 16);
            case Icon32 -> new Dimension2D(32, 32);
            case Defined -> Objects.requireNonNull(size, "Image size not defined.");
        };
        var view = new ImageView();
        view.setPreserveRatio(true);
        if (bounds != null) {
            view.setFitWidth(bounds.getWidth());
            view.setFitHeight(bounds.getHeight());
        }
        return view;
    }
    /** Creates an empty natural-size or preset icon view. */
    public static ImageView createImage(ImageSizeType sizeType) {
        return createImage(sizeType, null);
    }
    /** Loads a specific URL without changing the view's sizing. */
    public static boolean setImage(ImageView view, URL url) {
        return view != null && assign(view, new Icon(decode(open(url)), null));
    }
    /** Loads an asset using the view's requested dimensions to select the preferred folder. */
    public static boolean setImage(ImageView view, String fileName) {
        if (view == null || fileName == null || fileName.isBlank()) {
            return false;
        }
        boolean small = view.getFitWidth() == 16 && view.getFitHeight() == 16;
        var icon = small ? smallIcons.computeIfAbsent(fileName, name -> loadIcon(name, true))
                : loadIcon(fileName, false);
        return assign(view, icon);
    }
    /** Returns a new view or null when the resource is missing or unreadable as an image. */
    public static ImageView findImage(String fileName, ImageSizeType sizeType, Dimension2D size) {
        if (fileName == null || fileName.isBlank()) {
            return null;
        }
        var view = createImage(sizeType, size);
        return setImage(view, fileName) ? view : null;
    }
    /** Finds a natural-size or preset icon view. */
    public static ImageView findImage(String fileName, ImageSizeType sizeType) {
        return findImage(fileName, sizeType, null);
    }
    /** Fits the image inside the supplied bounds. */
    public static ImageView findImage(String fileName, Dimension2D size) {
        return findImage(fileName, ImageSizeType.Defined, size);
    }
    /** Uses the natural image dimensions. */
    public static ImageView findImage(String fileName) {
        return findImage(fileName, ImageSizeType.Undefined);
    }
    /** Prefers Images16 and fits the result inside a 16-pixel square. */
    public static ImageView findImage16(String fileName) {
        return findImage(fileName, ImageSizeType.Icon16);
    }
    /** Prefers Images32 and fits the result inside a 32-pixel square. */
    public static ImageView findImage32(String fileName) {
        return findImage(fileName, ImageSizeType.Icon32);
    }
}
