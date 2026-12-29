/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.remapp;

import java.math.BigDecimal;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.SSLContext;

import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TabPane;
import javafx.scene.control.ToolBar;
import javafx.scene.image.ImageView;
import javafx.stage.Stage;
import javafx.stage.Window;
import minierp.desktop.common.MainWindow;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import tripous.Sys;
import tripous.SysConfig;
import tripous.data.*;
import tripous.desktop.fx.*;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises commercial units and image attachments through a real remote product tab. */
class RemoteProductFormTest extends StartupFixture {
    private RemoteProductForm form;
    private RemoteFormDataModule product;
    private RemoteStartupTest.StartupOperations operations;
    private String id;

    //  ● Fixture
    /** Completes each data action outside the JavaFX thread. */
    private void execute(DataFormAction action) throws Exception {
        fx(() -> form.execute(action)).toCompletableFuture().get(15, TimeUnit.SECONDS);
    }
    /** Opens the sample coffee machine with the registry's product editor. */
    private void open(MainWindow main) throws Exception {
        var pager = fx(() -> {
            select(main, "Product");
            return (TabPane) main.getScene().lookup("#pagerContent");
        });
        form = until(() -> pager.getSelectionModel().getSelectedItem() != null
                && pager.getSelectionModel().getSelectedItem().getContent() instanceof RemoteProductForm selected
                && selected.isInListState() ? selected : null);
        product = fx(() -> assertInstanceOf(RemoteFormDataModule.class, form.dataFormContext().dataSource()));
        fx(() -> {
            assertNull(form.module());
            var row = product.listTable().findRow("Code", "000001");
            assertNotNull(row);
            product.listTable().setCurrentRow(row);
            return null;
        });
        execute(DataFormAction.Edit);
        id = fx(() -> (String) form.currentRow().get("Id"));
        assertEquals("000001", fx(() -> form.currentRow().get("Code")));
    }

    //  ● Units
    /** Retrieves the actual editor registered by the item page. */
    @SuppressWarnings("unchecked")
    private ComboBox<LookupItem> units(String field) {
        return (ComboBox<LookupItem>) form.itemPage().itemBinder().fieldBindings().stream()
                .filter(binding -> binding.fieldName().equals(field)).findFirst().orElseThrow().control();
    }
    /** Filters without changing the base lookup, even when the current choice becomes invalid. */
    private void commercialUnits() throws Exception {
        String unit = new SqlStore(Db.getDefaultConnectionInfo()).stringResult("select Id from UnitOfMeasure where Code='GRM'");
        var alternate = fx(() -> {
            assertFalse(product.hasChanges());
            return product.addDetailAsync(product.getTable("ProductUnitOfMeasure"));
        }).toCompletableFuture().get(10, TimeUnit.SECONDS);
        fx(() -> {
            var cboPrimary = units("PrimaryUnitOfMeasureId");
            var all = List.copyOf(cboPrimary.getItems());
            var cboSales = units("SalesUnitOfMeasureId");
            var cboPurchases = units("PurchaseUnitOfMeasureId");
            assertEquals(3, cboSales.getItems().size());
            assertEquals("Use Base Unit", cboPurchases.getItems().getFirst().displayText());

            alternate.set("UnitId", unit);
            alternate.set("Ratio", BigDecimal.TEN);
            alternate.set("IsActive", 1);
            cboSales.fireEvent(new Event(ComboBox.ON_SHOWING));
            var item = cboSales.getItems().stream().filter(choice -> unit.equals(choice.value())).findFirst().orElseThrow();
            cboSales.setValue(item);
            assertEquals(unit, form.currentRow().get("SalesUnitOfMeasureId"));
            alternate.set("IsActive", 0);
            cboSales.fireEvent(new Event(ComboBox.ON_SHOWING));
            assertEquals(3, cboSales.getItems().size());
            assertNull(cboSales.getValue());
            assertEquals(unit, form.currentRow().get("SalesUnitOfMeasureId"));
            cboSales.setValue(cboSales.getItems().getFirst());
            assertNull(form.currentRow().get("SalesUnitOfMeasureId"));
            alternate.set("IsActive", 1);
            alternate.set("Ratio", BigDecimal.ZERO);
            cboPurchases.fireEvent(new Event(ComboBox.ON_SHOWING));
            assertEquals(3, cboPurchases.getItems().size());
            alternate.set("Ratio", BigDecimal.TEN);
            cboPurchases.fireEvent(new Event(ComboBox.ON_SHOWING));
            cboPurchases.setValue(cboPurchases.getItems().stream().filter(choice -> unit.equals(choice.value()))
                    .findFirst().orElseThrow());
            assertEquals(unit, form.currentRow().get("PurchaseUnitOfMeasureId"));
            assertEquals(all, cboPrimary.getItems());
            form.itemPage().refresh();
            return null;
        });
        fx(() -> {
            var cboSales = units("SalesUnitOfMeasureId");
            assertEquals(4, cboSales.getItems().size());
            assertEquals("Use Base Unit", cboSales.getValue().displayText());
            return null;
        });
    }

    //  ● Images
    /** Locates the application's modal preview window. */
    private static Stage preview() {
        return Window.getWindows().stream().filter(Stage.class::isInstance).map(Stage.class::cast)
                .filter(stage -> "Product Image".equals(stage.getTitle())).findFirst().orElse(null);
    }
    /** Finds the command on the actual Home menu. */
    private MenuItem command(String title) {
        var home = (Button) ((ToolBar) form.getTop()).getItems().getFirst();
        form.updateHomeMenuItems();
        return home.getContextMenu().getItems().stream().filter(item -> title.equals(item.getText())).findFirst().orElseThrow();
    }
    /** Copies an existing test resource without re-encoding its bytes. */
    private Path image(Path target, String resource) throws Exception {
        try (var stream = RemoteProductFormTest.class.getResourceAsStream(resource)) {
            Files.copy(stream, target);
        }
        return target;
    }
    /** Verifies defaults, original bytes and commercial units after a fresh server read. */
    private void images(MainWindow main) throws Exception {
        var png = image(folder.resolve("p".repeat(98) + ".png"), "/tripous/images/accept.png");
        var jpeg = image(folder.resolve("Coffee.jpg"), "/tripous/desktop/fx/Tripous.jpg");
        operations.names.clear();
        for (var file : List.of(png, jpeg)) {
            fx(() -> form.addImage(form.currentRow(), file)).toCompletableFuture().get(10, TimeUnit.SECONDS);
            byte[] expected = Files.readAllBytes(file);
            fx(() -> {
                var row = product.getTable("ProductImage").currentRow();
                assertEquals(file == png ? "p".repeat(96) : "Coffee", row.get("Name"));
                assertEquals(id, row.get("ProductId"));
                assertTrue(Sys.toBoolean(row.get("IsActive")));
                assertFalse(Sys.toBoolean(row.get("IsDefault")));
                assertArrayEquals(expected, (byte[]) row.get("ImageBlob"));
                return null;
            });
        }
        assertEquals(2, operations.names.stream().filter("DataModule.GetRowDefaults"::equals).count());
        execute(DataFormAction.Save);
        assertFalse(fx(product::hasChanges));
        execute(DataFormAction.Refresh);
        byte[] expected = Files.readAllBytes(jpeg);
        byte[] expectedPng = Files.readAllBytes(png);
        fx(() -> {
            assertEquals(id, form.currentRow().get("Id"));
            assertEquals(4, units("SalesUnitOfMeasureId").getItems().size());
            assertEquals(form.currentRow().get("PurchaseUnitOfMeasureId"), units("PurchaseUnitOfMeasureId").getValue().value());
            var tblImages = product.getTable("ProductImage");
            assertArrayEquals(expectedPng, (byte[]) tblImages.findRow("Name", "p".repeat(96)).get("ImageBlob"));
            var row = tblImages.findRow("Name", "Coffee");
            assertNotNull(row);
            assertArrayEquals(expected, (byte[]) row.get("ImageBlob"));
            tblImages.setCurrentRow(row);
            form.dataFormContext().setForceReadOnly(true);
            assertTrue(command("Add Product Image").isDisable());
            var show = command("Preview Product Image");
            assertFalse(show.isDisable());
            show.fire();
            return null;
        });
        var dialog = until(RemoteProductFormTest::preview);
        fx(() -> {
            assertSame(main, dialog.getOwner());
            assertTrue(((ImageView) dialog.getScene().lookup("#imageView")).isPreserveRatio());
            assertTrue(dialog.getWidth() <= 720 && dialog.getHeight() <= 540);
            dialog.close();
            return null;
        });
    }
    /** Rejects bad files and skips stale input before requesting any server rows. */
    private void rejectedImages() throws Exception {
        int count = fx(() -> product.getTable("ProductImage").rowCount());
        operations.names.clear();
        var file = folder.resolve("bad.png");
        for (byte[] bytes : List.of(new byte[0], new byte[8 * 1024 * 1024 + 1], new byte[]{1, 2, 3},
                new byte[]{(byte) 0xff, (byte) 0xd8, (byte) 0xff})) {
            Files.write(file, bytes);
            var result = fx(() -> form.addImage(form.currentRow(), file));
            var error = assertThrows(ExecutionException.class, () -> result.toCompletableFuture().get(10, TimeUnit.SECONDS));
            assertInstanceOf(TripousDesktopException.class, error.getCause());
        }
        var png = image(folder.resolve("valid.png"), "/tripous/images/accept.png");
        var previous = fx(form::currentRow);
        execute(DataFormAction.Refresh);
        assertNotSame(previous, fx(form::currentRow));
        fx(() -> form.addImage(previous, png)).toCompletableFuture().get(10, TimeUnit.SECONDS);
        assertEquals(count, fx(() -> product.getTable("ProductImage").rowCount()));
        assertFalse(operations.names.contains("DataModule.GetRowDefaults"));
        operations.reject = "DataModule.GetRowDefaults";
        try {
            var result = fx(() -> form.addImage(form.currentRow(), png));
            assertThrows(ExecutionException.class, () -> result.toCompletableFuture().get(10, TimeUnit.SECONDS));
            assertEquals(count, fx(() -> product.getTable("ProductImage").rowCount()));
            assertFalse(fx(product::hasChanges));
        } finally {
            operations.reject = null;
        }
    }

    /** Attaches to an unsaved product using its temporary key and discards the entire draft. */
    private void insertImage() throws Exception {
        until(() -> form.canExecute(DataFormAction.List) ? Boolean.TRUE : null);
        fx(() -> {
            form.dataFormContext().setForceReadOnly(false);
            return null;
        });
        execute(DataFormAction.List);
        fx(() -> {
            assertTrue(command("Add Product Image").isDisable());
            assertTrue(command("Preview Product Image").isDisable());
            return null;
        });
        execute(DataFormAction.Insert);
        var path = folder.resolve("valid.png");
        fx(() -> {
            assertFalse(command("Add Product Image").isDisable());
            return form.addImage(form.currentRow(), path);
        }).toCompletableFuture().get(10, TimeUnit.SECONDS);
        var cancel = fx(() -> {
            var row = product.getTable("ProductImage").currentRow();
            assertEquals(form.currentRow().get("Id"), row.get("ProductId"));
            assertEquals("valid", row.get("Name"));
            return form.execute(DataFormAction.Cancel);
        });
        click(window(MessageBox.class), "Yes");
        cancel.toCompletableFuture().get(10, TimeUnit.SECONDS);
        assertTrue(fx(form::isInListState));
        assertFalse(fx(product::hasChanges));
    }

    //  ● Session
    /** Runs the product editor from an authenticated desktop session. */
    @Test
    @Timeout(90)
    void workspace() throws Exception {
        var path = folder.resolve("test.p12");
        var previous = SSLContext.getDefault();
        SSLContext.setDefault(tls(path));
        SysConfig.setAppFolderPath(folder);
        Platform.startup(() -> Platform.setImplicitExit(false));
        String password = UUID.randomUUID().toString();
        var application = host(path);
        application.addPrimarySources(Set.of(RemoteStartupTest.StartupOperations.class));
        try (var server = application.run("--minierp.load-sample-data=true",
                "--minierp.connection-string=Data Source=" + folder.resolve("products.db3"),
                "--minierp.bootstrap.user-name=tester", "--minierp.bootstrap.full-name=Test User",
                "--minierp.bootstrap.password=" + password)) {
            var root = URI.create("https://127.0.0.1:" + server.getEnvironment().getRequiredProperty("local.server.port") + "/");
            new RemoteConnectionSettings(root.toString()).save(root);
            var app = new App();
            var owner = start(app);
            login(window(LoginDialog.class), password, true);
            operations = server.getBean(RemoteStartupTest.StartupOperations.class);
            var main = ready(owner);
            open(main);
            rejectedImages();
            commercialUnits();
            images(main);
            insertImage();
            stop(app, owner);
        } finally {
            Platform.exit();
            SSLContext.setDefault(previous);
            SysConfig.setAppFolderPath(null);
        }
    }
}
