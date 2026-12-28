/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.desktop;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import javafx.event.Event;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ToolBar;
import javafx.scene.image.ImageView;
import javafx.stage.Stage;
import javafx.stage.Window;
import minierp.lib.ProductDataModule;
import minierp.lib.Registry;
import minierp.lib.SampleData;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.UserContext;
import tripous.data.*;
import tripous.desktop.fx.*;
import tripous.tests.fx.FxTest;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises both commercial selectors and the product image detail on SQLite. */
class ProductFormTest extends FxTest {
    private final DbConnectionInfo info = new DbConnectionInfo();
    private final String previous = DbConfig.defaultConnectionName();
    private ProductDataModule product;
    private ProductForm form;
    private String id;

    //  ● Fixture
    /** Opens the sample coffee machine with the real generated editors. */
    @BeforeEach
    void open(@TempDir Path directory) throws Exception {
        info.setName("ERP" + UUID.randomUUID().toString().substring(0, 8));
        info.setDbServerType(DbServerType.Sqlite);
        info.setConnectionString("Database=" + directory.resolve("products.db"));
        Db.connections().add(info);
        DbConfig.setDefaultConnectionName(info.name());
        SystemSchema.register(info.name()).execute();
        Registry.registerSchemas(info.name()).execute();
        var user = new AppUserAccounts(info).createFirstAdministrator("tester", "First User", UUID.randomUUID() + "Aa1!");
        SampleData.load(info, user.id());
        Registry.registerDescriptors();
        DataRegistry.modules().forEach(module -> module.setConnectionName(info.name()));
        DesktopRegistry.addForm("Product", "Product", "Inventory");
        id = new SqlStore(info).stringResult("select Id from Product where Code='000001'");
        product = (ProductDataModule) DataRegistry.modules().get("Product").create(new UserContext(user));
        onFx(() -> {
            form = new ProductForm();
            new Scene(form, 1000, 700);
            var opening = DataFormContext.create("Product", product).setStartAction(DataFormAction.Edit).setRowId(id);
            form.setup(opening).toCompletableFuture().join();
            return null;
        });
    }
    /** Releases all registrations and the private database. */
    @AfterEach
    void close() throws Exception {
        onFx(() -> {
            if (preview() != null) {
                preview().close();
            }
            if (form != null && !form.isDisposed()) {
                form.closeForm();
            }
            return null;
        });
        if (product != null) {
            product.close();
        }
        DesktopRegistry.forms().remove(DesktopRegistry.forms().find("Product"));
        DataRegistry.modules().clear();
        DataRegistry.locators().clear();
        DataRegistry.lookups().clear();
        DataRegistry.codeProviders().clear();
        DataRegistry.selectViews().clear();
        DataRegistry.configProperties().clear();
        DbConfig.setDefaultConnectionName(previous);
        Db.connections().remove(info.name());
        DbSchemas.remove(info.name());
    }

    //  ● Units
    /** Retrieves the actual editor registered by the item page. */
    @SuppressWarnings("unchecked")
    private ComboBox<LookupItem> units(String field) {
        return (ComboBox<LookupItem>) form.itemPage().itemBinder().fieldBindings().stream()
                .filter(binding -> binding.fieldName().equals(field)).findFirst().orElseThrow().control();
    }
    /** Filters without changing the base lookup, even when the current choice becomes invalid. */
    @Test
    void commercialUnits() throws Exception {
        String unit = new SqlStore(info).stringResult("select Id from UnitOfMeasure where Code='GRM'");
        onFx(() -> {
            var primary = units("PrimaryUnitOfMeasureId");
            var all = List.copyOf(primary.getItems());
            var sales = units("SalesUnitOfMeasureId");
            var purchases = units("PurchaseUnitOfMeasureId");
            assertEquals(3, sales.getItems().size());
            assertEquals("Use Base Unit", purchases.getItems().getFirst().displayText());
            assertFalse(product.hasChanges());
            var alternate = product.getTable("ProductUnitOfMeasure").addEmptyRow();
            alternate.set("UnitId", unit);
            alternate.set("Ratio", BigDecimal.TEN);
            alternate.set("IsActive", 1);
            sales.fireEvent(new Event(ComboBox.ON_SHOWING));
            var item = sales.getItems().stream().filter(choice -> unit.equals(choice.value())).findFirst().orElseThrow();
            sales.setValue(item);
            assertEquals(unit, form.currentRow().get("SalesUnitOfMeasureId"));
            alternate.set("IsActive", 0);
            sales.fireEvent(new Event(ComboBox.ON_SHOWING));
            assertEquals(3, sales.getItems().size());
            assertNull(sales.getValue());
            assertEquals(unit, form.currentRow().get("SalesUnitOfMeasureId"));
            sales.setValue(sales.getItems().getFirst());
            assertNull(form.currentRow().get("SalesUnitOfMeasureId"));
            assertEquals(all, primary.getItems());
            form.itemPage().refresh();
            return null;
        });
        onFx(() -> {
            var sales = units("SalesUnitOfMeasureId");
            assertEquals(3, sales.getItems().size());
            assertEquals("Use Base Unit", sales.getValue().displayText());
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
        try (var stream = ProductFormTest.class.getResourceAsStream(resource)) {
            Files.copy(stream, target);
        }
        return target;
    }
    /** Checks the original bytes, ownership, preview sizing and persistence through Save. */
    @Test
    void images(@TempDir Path directory) throws Exception {
        var png = image(directory.resolve("p".repeat(98) + ".png"), "/tripous/images/accept.png");
        var jpeg = image(directory.resolve("Coffee.jpg"), "/tripous/desktop/fx/Tripous.jpg");
        for (var file : List.of(png, jpeg)) {
            onFx(() -> form.addImage(form.currentRow(), file)).toCompletableFuture().get(10, TimeUnit.SECONDS);
            byte[] expected = Files.readAllBytes(file);
            onFx(() -> {
                var row = product.getTable("ProductImage").currentRow();
                assertEquals(file == png ? "p".repeat(96) : "Coffee", row.get("Name"));
                assertEquals(id, row.get("ProductId"));
                assertArrayEquals(expected, (byte[]) row.get("ImageBlob"));
                return null;
            });
        }
        onFx(() -> {
            form.execute(DataFormAction.Save).toCompletableFuture().join();
            var tblImages = product.getTable("ProductImage");
            tblImages.setCurrentRow(tblImages.rows().stream().filter(row -> "Coffee".equals(row.get("Name"))).findFirst().orElseThrow());
            form.dataFormContext().setForceReadOnly(true);
            assertTrue(command("Add Product Image").isDisable());
            var show = command("Preview Product Image");
            assertFalse(show.isDisable());
            show.fire();
            return null;
        });
        awaitFx(() -> preview() != null, "Image preview");
        onFx(() -> {
            var dialog = preview();
            assertTrue(((ImageView) dialog.getScene().lookup("#imageView")).isPreserveRatio());
            assertTrue(dialog.getWidth() <= 720 && dialog.getHeight() <= 540);
            dialog.close();
            return null;
        });
    }
    /** Rejects bad files and ignores a completed read for an earlier product. */
    @Test
    void rejectedImages(@TempDir Path directory) throws Exception {
        int count = product.getTable("ProductImage").rowCount();
        var file = directory.resolve("bad.png");
        for (byte[] bytes : List.of(new byte[0], new byte[8 * 1024 * 1024 + 1], new byte[]{1, 2, 3})) {
            Files.write(file, bytes);
            var result = onFx(() -> form.addImage(form.currentRow(), file));
            var error = assertThrows(ExecutionException.class, () -> result.toCompletableFuture().get(10, TimeUnit.SECONDS));
            assertInstanceOf(TripousDesktopException.class, error.getCause());
        }
        assertEquals(count, product.getTable("ProductImage").rowCount());
        var png = image(directory.resolve("valid.png"), "/tripous/images/accept.png");
        String next = new SqlStore(info).stringResult("select Id from Product where Code='000002'");
        int expected = new SqlStore(info).integerResult("select count(*) from ProductImage where ProductId=:Id", 0, new SqlParams().add("Id", next));
        onFx(() -> {
            var pending = form.addImage(form.currentRow(), png);
            assertTrue(product.edit(next));
            return pending;
        }).toCompletableFuture().get(10, TimeUnit.SECONDS);
        assertEquals(expected, product.getTable("ProductImage").rowCount());
    }
}
