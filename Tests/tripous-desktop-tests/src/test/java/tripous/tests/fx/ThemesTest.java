/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import javafx.application.ColorScheme;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeTableColumn;
import javafx.scene.control.TreeTableView;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.AppUser;
import tripous.UserContext;
import tripous.UserLevel;
import tripous.data.Config;
import tripous.data.ConfigScope;
import tripous.data.ConfigValueKind;
import tripous.data.DataRegistry;
import tripous.data.Db;
import tripous.data.DbConfig;
import tripous.data.DbConnectionInfo;
import tripous.data.Schemas;
import tripous.data.SqlStore;
import tripous.data.SystemSchema;
import tripous.desktop.demo.CustomerDemo;
import tripous.desktop.fx.Ui;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises actual JavaFX stylesheet changes and scoped configuration storage. */
class ThemesTest extends FxTest {
    private final List<String> previousThemes = Ui.supportedThemes();

    //  ● Private methods
    /** Reads the CSS background after JavaFX has resolved looked-up colors. */
    private static Color background(Scene scene) {
        var root = (StackPane) scene.getRoot();
        root.applyCss();
        return (Color) root.getBackground().getFills().getFirst().getFill();
    }
    /** Verifies that a scene has one palette and one shared stylesheet. */
    private static void checkSheets(Scene scene, String palette) {
        var styles = scene.getStylesheets();
        assertTrue(styles.getFirst().endsWith("/" + palette + ".css"), styles.toString());
        assertTrue(styles.get(1).endsWith("/controls.css"));
        assertEquals(2, styles.stream().filter(url -> url.contains("/tripous/desktop/fx/themes/")).count());
    }
    /** A user cannot write a system-only setting. Restore the selection and report the error. */
    private static void verifyRejectedSelection(UserContext user) throws Exception {
        var reported = new CompletableFuture<Throwable>();
        var previous = onFx(() -> {
            var thread = Thread.currentThread();
            var saved = thread.getUncaughtExceptionHandler();
            thread.setUncaughtExceptionHandler((source, failure) -> reported.complete(failure));
            return saved;
        });
        try {
            onFx(() -> {
                var cboTheme = new ComboBox<String>();
                Ui.initializeConfiguredThemeSelector(cboTheme, user);
                cboTheme.setValue("Light");
                assertEquals("Forest", cboTheme.getValue());
                assertEquals("Forest", Ui.getConfiguredTheme());
                return null;
            });
            assertInstanceOf(IllegalStateException.class, reported.get(5, TimeUnit.SECONDS));
        } finally {
            onFx(() -> {
                Thread.currentThread().setUncaughtExceptionHandler(previous);
                return null;
            });
        }
    }
    /** Returns the enabled names and displayed appearance to the host default. */
    @AfterEach
    void restore() throws Exception {
        onFx(() -> {
            Ui.setSupportedThemes(previousThemes);
            Ui.applyTheme(Ui.DEFAULT_THEME);
            return null;
        });
    }

    /** Samples the bottom and right edges of a blank field and the unused row beneath it. */
    private static void checkGridLines(Region grid, String rowStyle, String cellStyle) {
        var pixels = grid.snapshot(null, null).getPixelReader();
        var cell = grid.lookup(rowStyle + ":filled > " + cellStyle);
        assertNotNull(cell);
        var bounds = grid.sceneToLocal(cell.localToScene(cell.getBoundsInLocal()));
        int x = (int) bounds.getMaxX() - 1;
        int y = (int) bounds.getMaxY() - 1;
        int height = (int) bounds.getHeight();
        var background = pixels.getColor(x - 5, y + 5);
        assertNotEquals(background, pixels.getColor(x, y - 5));
        assertNotEquals(background, pixels.getColor(x - 5, y));
        assertEquals(background, pixels.getColor(x, y + 5));
        assertEquals(background, pixels.getColor(x - 5, y + height));
    }

    //  ● Appearance
    /** Real rows keep borders even for null values. Unused rows blend into the grid. */
    @Test
    void gridLinesEndAtLastRecord() throws Exception {
        onFx(() -> {
            Ui.setSupportedThemes(Ui.standardThemes());
            var grid = new TableView<String>();
            grid.getColumns().add(new TableColumn<>("Blank"));
            grid.getItems().add("Record");
            var tree = new TreeTableView<>(new TreeItem<>("Record"));
            tree.getColumns().add(new TreeTableColumn<>("Blank"));
            var stage = new Stage();
            stage.setScene(new Scene(new VBox(grid, tree), 280, 320));
            stage.show();
            try {
                for (String theme : Ui.standardThemes()) {
                    Ui.applyTheme(theme);
                    checkGridLines(grid, ".table-row-cell", ".table-cell");
                    checkGridLines(tree, ".tree-table-row-cell", ".tree-table-cell");
                }
            } finally {
                stage.close();
            }
            return null;
        });
    }
    /** Normalization uses the enabled names and the selector order follows the desktop contract. */
    @Test
    void resolvesSupportedNames() {
        assertEquals(List.of("Default", "Light", "Dark", "Slate", "Forest", "Coffee"), Ui.standardThemes());
        Ui.setSupportedThemes(List.of("Default", "Forest"));
        assertEquals("Forest", Ui.normalizeThemeName("FOREST"));
        assertEquals("Default", Ui.normalizeThemeName("Slate"));
        assertEquals("Default", Ui.normalizeThemeName(null));
        Ui.setSupportedThemes(List.of());
        assertEquals(List.of("Default"), Ui.supportedThemes());
        Ui.setSupportedThemes(null);
        assertEquals(List.of("Default"), Ui.supportedThemes());
    }
    /** Switches every palette on an existing stage and preserves the host's own rules. */
    @Test
    void switchesLiveAndFutureWindows(@TempDir Path folder) throws Exception {
        String local = Files.writeString(folder.resolve("host.css"), ".label { -fx-font-size: 15px; }")
                .toUri().toString();
        onFx(() -> {
            Ui.setSupportedThemes(Ui.standardThemes());
            var first = new Stage();
            var second = new Stage();
            var menu = new ContextMenu(new MenuItem("Options"));
            var btn = new Button("Menu");
            var scene = new Scene(new StackPane(btn), 300, 180);
            scene.getStylesheets().add(local);
            first.setScene(scene);
            first.show();
            try {
                for (var entry : Map.of("Light", "#F6F8FB", "Dark", "#17191D", "Slate", "#1C2530",
                        "Forest", "#182620", "Coffee", "#29211C").entrySet()) {
                    Ui.applyTheme(entry.getKey());
                    assertEquals(Color.web(entry.getValue()), background(scene));
                    assertEquals(local, scene.getStylesheets().getLast());
                }
                Ui.applyTheme("SLATE");
                Ui.applyTheme("Slate");
                checkSheets(scene, "slate");
                assertEquals(3, scene.getStylesheets().size());
                second.initOwner(first);
                second.setScene(new Scene(new StackPane(), 240, 150));
                second.show();
                checkSheets(second.getScene(), "slate");
                menu.show(btn, first.getX(), first.getY());
                Ui.applyTheme("Coffee");
                checkSheets(menu.getScene(), "coffee");
                checkSheets(second.getScene(), "coffee");
                checkSheets(scene, "coffee");
                menu.hide();
                second.setScene(new Scene(new StackPane(), 280, 160));
                checkSheets(second.getScene(), "coffee");
                second.hide();
                Ui.applyTheme("unknown");
                String system = Platform.getPreferences().getColorScheme() == ColorScheme.DARK ? "dark" : "light";
                checkSheets(scene, system);
                second.show();
                checkSheets(second.getScene(), system);
            } finally {
                menu.hide();
                second.close();
                first.close();
            }
            return null;
        });
    }
    /** Exercises the demo's database-independent selector through all six choices. */
    @Test
    @SuppressWarnings("unchecked")
    void previewsEveryThemeInTheDemo() throws Exception {
        onFx(() -> {
            var demo = new CustomerDemo();
            var stage = new Stage();
            try {
                demo.start(stage);
                var scene = stage.getScene();
                var cboTheme = (ComboBox<String>) scene.lookup("#cboTheme");
                assertEquals(Ui.standardThemes(), cboTheme.getItems());
                assertEquals("Dark", cboTheme.getValue());
                for (String name : cboTheme.getItems()) {
                    cboTheme.setValue(name);
                    scene.getRoot().applyCss();
                    assertEquals(3, scene.getStylesheets().size());
                    assertTrue(scene.getStylesheets().getLast().endsWith("customers.css"));
                    if (!name.equals("Default")) {
                        checkSheets(scene, name.toLowerCase(java.util.Locale.ROOT));
                    }
                }
            } finally {
                demo.stop();
                stage.close();
            }
            return null;
        });
    }

    //  ● Persistence
    /** Installs an isolated SQLite schema and verifies system inheritance and user overrides. */
    @Test
    void persistsByScopeAndRebindsSelector(@TempDir Path folder) throws Exception {
        var connection = new DbConnectionInfo();
        String name = "Themes." + UUID.randomUUID();
        String previous = DbConfig.defaultConnectionName();
        connection.setName(name);
        connection.setConnectionString("Database=" + folder.resolve("themes.db") + ";foreign_keys=true");
        Db.connections().add(connection);
        DbConfig.setDefaultConnectionName(name);
        try {
            SystemSchema.register(name).execute();
            new SqlStore(connection).execSql("""
                    INSERT INTO SYS_APP_USER (Id, UserName, Password, Salt, FullName, UserLevelId)
                    VALUES ('reader', 'reader', 'fixture', 'fixture', 'Reader', 2)
                    """);
            var user = new UserContext(AppUser.builder().id("reader").userLevel(UserLevel.User).build(),
                    SystemSchema.DEFAULT_COMPANY_ID);
            Ui.registerThemeSetting(EnumSet.of(ConfigScope.System, ConfigScope.User));
            var definition = DataRegistry.configProperties().get("Ui.Theme");
            assertEquals("Theme", definition.titleKey());
            assertEquals("Appearance", definition.groupName());
            assertEquals(ConfigValueKind.String, definition.kind());
            assertEquals("Dark", Ui.getConfiguredTheme());
            Config.setApplicationValue(Ui.THEME, "unknown");
            assertEquals("Dark", Ui.getConfiguredTheme(user));
            Config.setApplicationValue(Ui.THEME, "sLaTe");
            assertEquals("Slate", Ui.getConfiguredTheme(user));
            var writes = new AtomicInteger();
            definition.setApplyValueFunc((property, value) -> writes.incrementAndGet());
            onFx(() -> {
                var cboTheme = new ComboBox<String>();
                Ui.initializeConfiguredThemeSelector(cboTheme);
                assertEquals("Slate", cboTheme.getValue());
                assertEquals(Ui.standardThemes(), cboTheme.getItems());
                assertEquals(0, writes.get());
                cboTheme.setValue("Forest");
                assertEquals("Forest", Ui.getConfiguredTheme(user));
                Ui.initializeConfiguredThemeSelector(cboTheme, user);
                cboTheme.setValue("Coffee");
                assertEquals("Coffee", Ui.getConfiguredTheme(user));
                assertEquals("Forest", Ui.getConfiguredTheme());
                assertEquals(2, writes.get());
                Ui.initializeConfiguredThemeSelector(cboTheme);
                assertEquals("Forest", cboTheme.getValue());
                assertEquals("Coffee", Ui.getConfiguredTheme(user));
                assertEquals(2, writes.get());
                return null;
            });
            assertEquals("Coffee", Config.getValue(Ui.THEME, ConfigScope.User, user));
            assertEquals("Forest", Config.getValue(Ui.THEME, ConfigScope.System, null));
            definition.setScopes(EnumSet.of(ConfigScope.System));
            verifyRejectedSelection(user);
        } finally {
            DataRegistry.configProperties().remove(DataRegistry.configProperties().find(Ui.THEME));
            Schemas.list().remove(Schemas.find("System", name));
            DbConfig.setDefaultConnectionName(previous);
            Db.connections().remove(name);
        }
    }
}
