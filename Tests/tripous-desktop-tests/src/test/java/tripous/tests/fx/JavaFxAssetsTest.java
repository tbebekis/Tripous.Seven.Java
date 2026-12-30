/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import javafx.application.ColorScheme;
import javafx.application.Platform;
import javafx.geometry.Dimension2D;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tripous.TripousImages;
import tripous.desktop.fx.ImageSizeType;
import tripous.desktop.fx.JavaFxAssets;
import tripous.desktop.fx.ToolBar;
import tripous.desktop.fx.Ui;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises packaged application assets alongside the shared core images. */
class JavaFxAssetsTest extends FxTest {
    //  ● Fixtures
    /** Makes the application resources visible through their package. */
    @BeforeAll
    static void registerAssets() {
        assertNull(JavaFxAssets.findUrl("choice.png"));
        JavaFxAssets.register(JavaFxAssetsTest.class);
        JavaFxAssets.register(JavaFxAssetsTest.class);
    }
    /** Compares the actual source pixels independently of the view dimensions. */
    private static void assertSource(String fileName, ImageView view) throws Exception {
        assertSource(fileName, view, false);
    }
    /** Compares the selected palette with the corresponding packaged PNG. */
    private static void assertSource(String fileName, ImageView view, boolean dark) throws Exception {
        try (var stream = TripousImages.open(fileName, dark)) {
            var expected = new Image(stream);
            var actual = view.getImage();
            assertEquals(expected.getWidth(), actual.getWidth());
            assertEquals(expected.getHeight(), actual.getHeight());
            for (int y = 0; y < expected.getHeight(); y++) {
                for (int x = 0; x < expected.getWidth(); x++) {
                    assertEquals(expected.getPixelReader().getArgb(x, y), actual.getPixelReader().getArgb(x, y));
                }
            }
        }
    }

    //  ● Resource lookup
    /** Checks the desktop copies directly, including the icon also present in core. */
    @Test
    void desktopIcons() throws Exception {
        onFx(() -> {
            for (var name : new String[]{"folder16.png", "item16.png", "table16.png"}) {
                var url = JavaFxAssets.findUrl("Images16", name);
                assertNotNull(url, name);
                try (var stream = url.openStream()) {
                    var image = new Image(stream);
                    assertFalse(image.isError(), name);
                    assertEquals(16, image.getWidth());
                    assertEquals(16, image.getHeight());
                }
                assertNotNull(JavaFxAssets.findImage16(name));
            }
            return null;
        });
    }
    /** Verifies folder order, resource paths, fresh streams and missing names. */
    @Test
    void resolvesAssets() throws Exception {
        assertEquals("Files/sample.txt", JavaFxAssets.combine("Files/", "/sample.txt"));
        assertEquals(JavaFxAssetsTest.class.getResource("Images32/choice.png"), JavaFxAssets.findUrl("choice.png"));
        assertEquals(JavaFxAssetsTest.class.getResource("Images16/choice.png"),
                JavaFxAssets.findUrl(new String[]{"Images16", "Images32"}, "choice.png"));
        assertEquals(JavaFxAssets.findUrl("Files", "sample.txt"),
                JavaFxAssets.findUrlByPath("/tripous/tests/fx/Files/sample.txt"));
        try (var first = JavaFxAssets.findAsset("sample.txt"); var second = JavaFxAssets.findAsset("sample.txt")) {
            assertNotSame(first, second);
            assertEquals("Application asset", new String(first.readAllBytes()).strip());
            assertTrue(second.read() >= 0);
        }
        assertNull(JavaFxAssets.findAsset("../choice.png"));
        assertNull(JavaFxAssets.findAsset(null));
        assertNull(JavaFxAssets.findAsset("missing.png"));
    }
    /** Prefers the requested folder and retains the core and alternate-size fallbacks. */
    @Test
    void selectsSourceBySize() throws Exception {
        onFx(() -> {
            assertSource("accept.png", JavaFxAssets.findImage16("choice.png"));
            assertSource("accept.png", JavaFxAssets.findImage("choice.png", new Dimension2D(16, 16)));
            assertSource("error.png", JavaFxAssets.findImage32("choice.png"));
            assertSource("error.png", JavaFxAssets.findImage("choice.png"));
            assertSource("folder.png", JavaFxAssets.findImage16("large-only.png"));
            assertSource("folder.png", JavaFxAssets.findImage32("small-only.png"));
            assertSource("accept.png", JavaFxAssets.findImage16("accept.png"));
            return null;
        });
    }
    /** Preserves existing content when the requested replacement is unavailable. */
    @Test
    void replacesImage() throws Exception {
        onFx(() -> {
            var view = JavaFxAssets.createImage(ImageSizeType.Icon16);
            assertTrue(JavaFxAssets.setImage(view, "choice.png"));
            assertSource("accept.png", view);
            assertTrue(JavaFxAssets.setImage(view, JavaFxAssets.findUrl("choice.png")));
            assertSource("error.png", view);
            var previous = view.getImage();
            assertFalse(JavaFxAssets.setImage(view, "missing.png"));
            assertFalse(JavaFxAssets.setImage(view, "sample.txt"));
            assertFalse(JavaFxAssets.setImage(null, "choice.png"));
            assertSame(previous, view.getImage());
            assertNull(JavaFxAssets.findImage("missing.png"));
            return null;
        });
    }

    //  ● Presentation
    /** Already created toolbar and tree graphics follow the palette without changing application images. */
    @Test
    void switchesPalettes() throws Exception {
        onFx(() -> {
            var previous = Ui.supportedThemes();
            try {
                Ui.setSupportedThemes(Ui.standardThemes());
                Ui.applyTheme("Light");
                var button = new ToolBar().addButton("accept.png", "Accept");
                var node = Ui.createLeafNode("Folder", 1, "folder16.png");
                var leaf = (ImageView) node.getGraphic();
                var light = leaf.getImage();
                var custom = JavaFxAssets.findImage16("choice.png");
                var replaced = JavaFxAssets.findImage16("accept.png");
                assertTrue(JavaFxAssets.setImage(replaced, JavaFxAssets.findUrl("choice.png")));
                for (var theme : new String[]{"Dark", "Light", "Slate", "Light", "Forest", "Light", "Coffee", "Default"}) {
                    Ui.applyTheme(theme);
                    boolean dark = theme.equals("Default") ? Platform.getPreferences().getColorScheme() == ColorScheme.DARK
                            : !theme.equals("Light");
                    assertSource("accept.png", (ImageView) button.getGraphic(), dark);
                    assertSame(leaf, node.getGraphic());
                    assertEquals(dark, light != leaf.getImage());
                    assertSame(leaf.getImage(), JavaFxAssets.findImage16("folder16.png").getImage());
                    assertSource("accept.png", custom);
                    assertSource("error.png", replaced);
                }
            } finally {
                Ui.setSupportedThemes(previous);
                Ui.applyTheme(Ui.DEFAULT_THEME);
            }
            return null;
        });
    }
    /** Covers the C# identifiers, natural size and explicit bounds. */
    @Test
    void sizesViews() throws Exception {
        onFx(() -> {
            for (var type : ImageSizeType.values()) {
                assertSame(type, ImageSizeType.fromValue(type.ordinal()));
            }
            assertThrows(IllegalArgumentException.class, () -> ImageSizeType.fromValue(4));
            assertThrows(NullPointerException.class, () -> JavaFxAssets.createImage(ImageSizeType.Defined));
            var custom = JavaFxAssets.findImage("choice.png", new Dimension2D(24, 18));
            assertEquals(24, custom.getFitWidth());
            assertEquals(18, custom.getFitHeight());
            assertTrue(custom.isPreserveRatio());
            assertEquals(0, JavaFxAssets.findImage("choice.png").getFitWidth());
            assertEquals(32, JavaFxAssets.findImage32("choice.png").getFitWidth());
            return null;
        });
    }
    /** Uses a larger toolbar source while tree nodes retain shared small icons. */
    @Test
    void usesApplicationIconsInControls() throws Exception {
        onFx(() -> {
            var btn = new ToolBar().addButton("choice.png", "Choice");
            var icon = (ImageView) btn.getGraphic();
            var leaf = (ImageView) Ui.createLeafNode("Choice", 1, "choice.png").getGraphic();
            assertSource("error.png", icon);
            assertSource("accept.png", leaf);
            assertEquals(24, icon.getFitWidth());
            assertEquals(16, leaf.getFitHeight());
            assertNotSame(icon, leaf);
            assertNotSame(icon.getImage(), leaf.getImage());
            assertSame(JavaFxAssets.findImage16("choice.png").getImage(), leaf.getImage());
            return null;
        });
    }
}
