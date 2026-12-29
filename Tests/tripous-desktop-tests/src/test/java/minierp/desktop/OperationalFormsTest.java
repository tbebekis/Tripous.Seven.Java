/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.desktop;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.sql.SQLException;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;

import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableView;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.ToolBar;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;
import minierp.common.StockTradeOperation;
import minierp.common.TradeStatus;
import minierp.desktop.common.AppDashboardForm;
import minierp.desktop.common.SelectViewForm;
import minierp.lib.AppDashboard;
import minierp.lib.DocumentDataModule;
import minierp.lib.MiniErpForms;
import minierp.lib.Registry;
import minierp.lib.SalesOrderDataModule;
import minierp.lib.SampleData;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tripous.Json;
import tripous.TypeStore;
import tripous.UserContext;
import tripous.data.*;
import tripous.desktop.fx.*;
import tripous.tests.fx.FxTest;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises registered local Mini ERP forms against a private sample company. */
class OperationalFormsTest extends FxTest {
    private final DbConnectionInfo info = new DbConnectionInfo();
    private final String previous = DbConfig.defaultConnectionName();
    private final List<FormDef> previousForms = List.copyOf(DesktopRegistry.forms());
    private SqlStore store;
    private UserContext context;
    private DocumentDataModule document;
    private DocumentDataForm form;
    private Stage owner;

    //  ● Fixture
    /** Registers the desktop catalog against a private sample company. */
    @BeforeEach
    void prepare(@TempDir Path directory) throws Exception {
        info.setName("ERP" + UUID.randomUUID().toString().substring(0, 8));
        info.setDbServerType(DbServerType.Sqlite);
        info.setConnectionString("Database=" + directory.resolve("documents.db"));
        Db.connections().add(info);
        DbConfig.setDefaultConnectionName(info.name());
        SystemSchema.register(info.name()).execute();
        Registry.registerSchemas(info.name()).execute();
        var user = new AppUserAccounts(info).createFirstAdministrator("tester", "First User", UUID.randomUUID() + "Aa1!");
        SampleData.load(info, user.id());
        Registry.registerDescriptors();
        DataRegistry.modules().forEach(module -> module.setConnectionName(info.name()));
        store = new SqlStore(info);
        context = new UserContext(user, store.stringResult("select CompanyId from Warehouse where Code='WH-000001'"));
        DesktopFormRegistry.registerForms();
    }
    /** Closes all openings before releasing the work tables and connection. */
    @AfterEach
    void release() throws Exception {
        onFx(() -> {
            for (var window : List.copyOf(Window.getWindows())) {
                if (window instanceof MessageBox || window instanceof InputBox || window instanceof AppFormDialog) {
                    window.hide();
                }
            }
            if (form != null && !form.isDisposed()) {
                form.closeForm();
            }
            if (owner != null) {
                owner.close();
            }
            return null;
        });
        if (document != null) {
            document.close();
        }
        DesktopRegistry.forms().removeIf(item -> !previousForms.contains(item));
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
    /** Builds a real form through the class name in its definition. */
    private void open(String name, Object id) {
        var opening = DataFormContext.create(name, document).setStartAction(id == null ? DataFormAction.Insert : DataFormAction.Edit)
                .setRowId(id);
        form = (DocumentDataForm) opening.createForm();
        owner = new Stage();
        owner.setScene(new Scene(form, 1000, 700));
        form.setup(opening).toCompletableFuture().join();
        owner.show();
    }
    /** Saves an incoming stock transaction or a partner payment. */
    private Object draft(String name) throws SQLException {
        document = (DocumentDataModule) DataRegistry.modules().get(name).create(context);
        document.insert();
        if (name.equals("StockTrade")) {
            document.currentRow().set("OperationTypeId", StockTradeOperation.Receipt.value());
            var line = document.getTable("StockTradeLine").addNewRow();
            line.set("ProductId", store.stringResult("select Id from Product where Code='000001'"));
            line.set("Quantity", BigDecimal.TWO);
            line.set("UnitCost", BigDecimal.TEN);
        } else {
            document.currentRow().set("PersonId", store.stringResult("select PersonId from Trade"));
            document.currentRow().set("Amount", new BigDecimal("90"));
        }
        return document.commit(true);
    }
    /** Locates a toolbar command by its accessible title. */
    private Button command(DataForm target, String title) {
        return ((ToolBar) target.getTop()).getItems().stream().filter(Button.class::isInstance)
                .map(Button.class::cast).filter(button -> title.equals(button.getAccessibleText())).findFirst().orElseThrow();
    }
    /** Finds the currently displayed application dialog. */
    private static <T extends Window> T window(Class<T> type) {
        return Window.getWindows().stream().filter(type::isInstance).map(type::cast).findFirst().orElse(null);
    }
    /** Answers the current question or dismisses the posting notification. */
    private void answer(String text) throws Exception {
        awaitFx(() -> window(MessageBox.class) != null, text);
        onFx(() -> {
            window(MessageBox.class).getScene().getRoot().lookupAll(".button").stream().filter(Button.class::isInstance)
                    .map(Button.class::cast).filter(button -> text.equals(button.getText())).findFirst().orElseThrow().fire();
            return null;
        });
    }

    //  ● Projects
    /** Displays the cost center name and persists both a replacement key and a cleared selection. */
    @Test
    void projectCostCenter() throws Exception {
        var project = store.select("""
                select P.Id, C.Name from Project P join CostCenter C on C.Id = P.CostCenterId order by P.Code
                """).rows().getFirst();
        var id = project.get("Id");
        try (var module = DataRegistry.modules().get("Project").create(context)) {
            assertTrue(module.edit(id));
            for (boolean clear : List.of(false, true)) {
                var expected = onFx(() -> {
                    try (var page = new ItemPage()) {
                        page.context().setModule(module);
                        page.bind();
                        var field = page.itemBinder().fieldBindings().stream()
                                .filter(binding -> binding.fieldName().equals("CostCenterId")).findFirst().orElseThrow();
                        ComboBox<?> cbo = assertInstanceOf(ComboBox.class, field.control());
                        if (clear) {
                            cbo.getSelectionModel().clearSelection();
                            return null;
                        }
                        assertEquals(project.get("Name"), cbo.getValue().toString());
                        var original = module.currentRow().get("CostCenterId");
                        var item = field.lookupSource().getList().stream()
                                .filter(choice -> !choice.isNullItem() && !original.equals(choice.value()))
                                .findFirst().orElseThrow();
                        cbo.getSelectionModel().select(cbo.getItems().indexOf(item));
                        return item.value();
                    }
                });
                assertEquals(expected, module.currentRow().get("CostCenterId"));
                module.commit(true);
                assertTrue(module.edit(id));
                assertEquals(expected, module.currentRow().get("CostCenterId"));
            }
        }
    }

    //  ● Source references
    /** Opens the generated item page while retaining the source keys in the loaded rows. */
    private void checkSourceFields(String name) throws Exception {
        try (var module = DataRegistry.modules().get(name).create(context)) {
            assertTrue(module.edit(store.stringResult("select Id from " + name + " where SourceId is not null")));
            var row = module.currentRow();
            assertNotNull(row.get("SourceId"), name);
            onFx(() -> {
                try (var page = new ItemPage()) {
                    page.context().setModule(module);
                    page.bind();
                    var fields = page.itemBinder().fieldBindings().stream().map(FieldBinding::fieldName).toList();
                    assertTrue(fields.containsAll(List.of("SourceModule", "SourceTable")), name);
                    assertFalse(fields.contains("SourceId"), name);
                    if (name.equals("StockReservation")) {
                        assertEquals("line", row.get("SourceLineId"));
                        assertFalse(fields.contains("SourceLineId"));
                    } else {
                        assertTrue(fields.contains("DocumentCode"), name);
                    }
                    if (name.equals("JournalEntry")) {
                        var grid = page.getDetailInfo("JournalEntryLine").grid();
                        assertEquals(row.get("SourceId"), grid.getItems().getFirst().get("SourceId"));
                        page.applyIdColumnsVisible(true);
                        var columns = grid.getVisibleLeafColumns().stream().map(column -> column.getId()).toList();
                        assertTrue(columns.containsAll(List.of("SourceModule", "SourceTable")));
                        assertFalse(columns.contains("SourceId"));
                    }
                }
                return null;
            });
        }
    }
    /** Checks stock, finance and accounting forms against a posted sale and a sample reservation. */
    @Test
    void sourceReferences() throws Exception {
        try (var order = (SalesOrderDataModule) DataRegistry.modules().get("SalesOrder").create(context)) {
            var id = store.stringResult("select Id from Trade where Code='DRAFT-SO-SAMPLE-001'");
            assertTrue(order.edit(id));
            order.post();
            assertTrue(order.edit(id));
            try (var delivery = order.createDeliveryNote()) {
                var deliveryId = delivery.commit(true);
                delivery.post();
                assertTrue(delivery.edit(deliveryId));
                try (var invoice = delivery.createInvoice()) {
                    invoice.commit(true);
                    invoice.post();
                }
            }
        }
        store.execSql("""
                insert into StockReservation (Id, ProductId, WarehouseId, ReservedQuantity, ExecutedQuantity,
                    SourceModule, SourceTable, SourceId, SourceLineId, CreatedAt)
                select 'reservation', ProductId, WarehouseId, 5, 2, 'SalesOrder', 'Trade', 'order', 'line', CreatedAt
                from StockMovement where DocumentCode='OPENING-STOCK-MAIN' and ProductId in
                    (select Id from Product where Code='000001')
                """);
        for (String name : List.of("StockMovement", "FinanceMovement", "JournalEntry", "StockReservation")) {
            checkSourceFields(name);
        }
    }

    //  ● Registry
    /** Checks explicit locator titles and the direction of each cancellation link in generated item labels. */
    @Test
    void locatorTitles() throws Exception {
        onFx(() -> {
            int checked = 0;
            for (var entry : MiniErpForms.create()) {
                var tbl = DataRegistry.modules().get(entry.name()).table();
                for (var field : tbl.getBindableFields()) {
                    if (!field.isLocator()) {
                        continue;
                    }
                    String path = entry.name() + "." + field.name();
                    assertFalse(field.isTitleKeyEmpty(), path);
                    var caption = UiFactory.createFieldLabel(field);
                    var label = caption.getText().replace('\u00A0', ' ');
                    assertFalse(label.endsWith(" Id") || label.endsWith(" Id *"), path);
                    String expected = switch (field.name()) {
                        case "CustomerId" -> "Customer";
                        case "ProductId" -> "Product";
                        case "ManagerPersonId" -> "Manager";
                        case "ResponsiblePersonId" -> "Responsible Person";
                        case "LastMovementId" -> "Last Movement";
                        case "CancelledMovementId" -> "Cancels Movement";
                        case "CancellationMovementId" -> "Cancelled By Movement";
                        case "CancelledPaymentId", "CancelledDocumentId", "CancelsStockTradeId" -> "Cancels Document";
                        case "CancellationPaymentId", "CancellationDocumentId", "CancelledByStockTradeId" -> "Cancelled By Document";
                        default -> null;
                    };
                    if (expected != null) {
                        assertEquals(expected, field.titleKey(), path);
                        assertEquals(expected, caption.getTooltip().getText(), path);
                        assertEquals(expected + (field.isRequired() ? " *" : ""), label, path);
                        checked++;
                    }
                }
            }
            assertEquals(27, checked);
            return null;
        });
    }
    /** Constructs every form and checks its desktop policy against the shared catalog. */
    @Test
    void desktopRegistry() throws Exception {
        var catalog = MiniErpForms.create();
        var forms = DesktopRegistry.forms();
        assertEquals(previousForms.size() + 72, forms.size());
        assertEquals(previousForms, forms.stream().limit(previousForms.size()).toList());
        assertEquals(catalog.stream().map(MiniErpForms.Entry::name).toList(),
                forms.stream().skip(previousForms.size()).map(FormDef::name).toList());
        var specialized = List.of("Product", "StockCount", "StockTrade", "JournalEntry",
                "CustomerReceipt", "SupplierPayment", "CustomerReceiptCancellation", "SupplierPaymentCancellation",
                "SalesOrder", "SalesDeliveryNote", "SalesReturn", "SalesInvoice", "SalesCreditNote", "SalesCancellation",
                "PurchaseOrder", "PurchaseDeliveryNote", "PurchaseReturn", "PurchaseInvoice", "PurchaseCreditNote",
                "PurchaseCancellation");
        onFx(() -> {
            for (var entry : catalog) {
                String name = entry.name();
                var formDef = forms.get(name);
                var module = DataRegistry.modules().get(name);
                assertEquals(name, formDef.module());
                assertEquals(entry.group(), formDef.group(), name);
                assertEquals(entry.isReadOnly(), formDef.isReadOnly(), name);
                assertFalse(formDef.isTitleKeyEmpty(), name);
                if (name.startsWith("Sys")) {
                    assertEquals(module.securityLevel(), formDef.securityLevel(), name);
                }
                String expected = switch (name) {
                    case "SysLang" -> SysLanguagesForm.class.getName();
                    case "SysAppUsers" -> SysAppUsersForm.class.getName();
                    default -> specialized.contains(name) ? "minierp.desktop." + name + "Form" : DataForm.class.getName();
                };
                assertEquals(expected, formDef.className(), name);
                assertSame(TypeStore.get(expected), formDef.create().getClass(), name);
            }
            return null;
        });
        assertEquals("People", forms.get("Person").titleKey());
        assertEquals("Salespeople", forms.get("SalesPerson").titleKey());
        assertEquals("Units of Measure", forms.get("UnitOfMeasure").titleKey());
        assertEquals("System log", forms.get("SysLog").titleKey());
        assertEquals("Product Categories", forms.get("Category").titleKey());
        assertEquals("Product Tax Groups", forms.get("TaxProductGroup").titleKey());
        assertEquals("Sales Orders", forms.get("SalesOrder").titleKey());
        assertThrows(IllegalStateException.class, DesktopFormRegistry::registerForms);
        assertEquals(previousForms.size() + 72, forms.size());
    }

    //  ● Queries
    /** Loads all four registered queries through the workspace form using real SQLite results. */
    @Test
    void selectViews() throws Exception {
        assertEquals(4, DataRegistry.selectViews().size());
        for (var definition : DataRegistry.selectViews()) {
            var view = definition.create(context);
            var source = new SelectViewForm.Source(definition, values -> CompletableFuture.supplyAsync(() -> {
                try {
                    return view.executeFiltered(values);
                } catch (SQLException failure) {
                    throw new CompletionException(failure);
                }
            }));
            var query = onFx(SelectViewForm::new);
            try {
                var stage = onFx(() -> {
                    new Scene(query, 1000, 650);
                    return query.setup(FormContext.create(SelectViewForm.class, FormDisplayMode.TabItem, null, source));
                });
                stage.toCompletableFuture().get(10, TimeUnit.SECONDS);
                onFx(() -> {
                    query.applyCss();
                    query.layout();
                    var grid = (TableView<?>) query.lookup("#gridResults");
                    assertFalse(grid.getColumns().isEmpty(), definition.name());
                    assertFalse(grid.isEditable());
                    assertEquals(definition.select().filterDefs().size(), query.lookupAll(".sql-filter").size());
                    return null;
                });
            } finally {
                onFx(query::closeForm);
            }
        }
    }

    //  ● Dashboard
    /** Requests one refresh and checks that a second click cannot start a competing load. */
    private CompletableFuture<List<DataTable>> refreshDashboard(AppDashboardForm dashboard,
            List<CompletableFuture<List<DataTable>>> loads) throws Exception {
        return onFx(() -> {
            int before = loads.size();
            var refresh = (Button) dashboard.lookup("#btnRefresh");
            assertFalse(refresh.isDisabled());
            refresh.fire();
            assertTrue(refresh.isDisabled());
            refresh.fire();
            assertEquals(before + 1, loads.size());
            return loads.getLast();
        });
    }
    /** Verifies that every table owned by an obsolete result was closed. */
    private void checkReleased(List<DataTable> tables) {
        for (var tbl : tables) {
            assertThrows(IllegalStateException.class, tbl::defaultView, tbl.name());
        }
    }
    /** Exercises real SQLite results, rejected replacements, JSON metrics and late completion. */
    @Test
    void dashboard() throws Exception {
        var loads = new ArrayList<CompletableFuture<List<DataTable>>>();
        AppDashboardForm.Source source = () -> {
            var pending = new CompletableFuture<List<DataTable>>();
            loads.add(pending);
            return pending;
        };
        var dashboard = onFx(AppDashboardForm::new);
        try {
            var startup = onFx(() -> {
                new Scene(dashboard, 1100, 700);
                var stage = dashboard.setup(FormContext.create(AppDashboardForm.class, FormDisplayMode.TabItem, null, source));
                dashboard.applyCss();
                dashboard.layout();
                return stage;
            });
            var initial = new AppDashboard().load();
            initial.getLast().addRow("Sales", "EUR", new BigDecimal("1234.56"));
            loads.getFirst().complete(initial);
            startup.toCompletableFuture().get(10, TimeUnit.SECONDS);
            var tabs = onFx(() -> (TabPane) dashboard.lookup("#tabDashboard"));
            var metrics = onFx(() -> (GridPane) dashboard.lookup("#pnlMetrics"));
            var original = onFx(() -> {
                assertEquals(6, metrics.getChildren().size());
                var sales = (VBox) metrics.getChildren().getFirst();
                assertEquals("Sales", ((Label) sales.getChildren().getFirst()).getText());
                assertEquals(3, sales.getChildren().size());
                assertEquals(NumberFormat.getNumberInstance().format(1234.56) + " EUR",
                        ((Label) sales.getChildren().getLast()).getText());
                assertEquals(List.of("Top Customers", "Top Suppliers", "Stock Snapshot", "Posted Invoice Totals by Currency",
                        "Stock Value by Warehouse", "Finance Balances by Currency"),
                        tabs.getTabs().stream().map(Tab::getText).toList());
                for (var tab : tabs.getTabs()) {
                    var grid = (TableView<?>) tab.getContent();
                    assertFalse(grid.isEditable());
                    assertFalse(grid.getColumns().isEmpty());
                }
                tabs.getSelectionModel().select(4);
                return tabs.getTabs().get(4);
            });
            for (String defect : List.of("missing", "duplicate", "column", "empty", "blank", "amount", "failure")) {
                var pending = refreshDashboard(dashboard, loads);
                var rejected = new ArrayList<DataTable>();
                if (defect.equals("failure")) {
                    pending.completeExceptionally(new IllegalStateException("Load failed"));
                } else {
                    rejected.addAll(new AppDashboard().load());
                    var tblMetrics = rejected.getLast();
                    var tblFinance = rejected.stream().filter(tbl -> tbl.name().equals("FinanceBalances")).findFirst().orElseThrow();
                    switch (defect) {
                        case "missing" -> tblFinance.setName("Other");
                        case "duplicate" -> rejected.add(tblFinance.copy());
                        case "column" -> assertTrue(tblFinance.removeColumn("Balance"));
                        case "empty" -> tblMetrics.clearRows();
                        case "blank" -> tblMetrics.rows().getFirst().set("Metric", "  ");
                        case "amount" -> tblMetrics.rows().getFirst().set("Amount", null);
                    }
                    pending.complete(rejected);
                }
                answer("Close");
                awaitFx(() -> !dashboard.lookup("#btnRefresh").isDisabled(), defect);
                checkReleased(rejected);
                onFx(() -> {
                    assertSame(original, tabs.getSelectionModel().getSelectedItem());
                    assertFalse(((TableView<?>) original.getContent()).getColumns().isEmpty());
                    assertEquals(6, metrics.getChildren().size());
                    return null;
                });
            }
            var restored = initial.stream().map(tbl -> {
                if (!tbl.name().equals("Metrics")) {
                    return tbl.copy();
                }
                var packet = Json.deserialize(Json.serialize(new JsonDataTable(tbl)), JsonDataTable.class);
                var tblCopy = tbl.clone();
                packet.rowsTo(tblCopy);
                return tblCopy;
            }).toList();
            refreshDashboard(dashboard, loads).complete(restored);
            awaitFx(() -> !dashboard.lookup("#btnRefresh").isDisabled(), "Dashboard retry");
            checkReleased(initial);
            onFx(() -> {
                assertEquals(4, tabs.getSelectionModel().getSelectedIndex());
                assertNotSame(original, tabs.getSelectionModel().getSelectedItem());
                assertTrue(((TableView<?>) original.getContent()).getColumns().isEmpty());
                return null;
            });
            var pending = refreshDashboard(dashboard, loads);
            onFx(() -> {
                ((Button) dashboard.lookup("#btnClose")).fire();
                assertTrue(dashboard.isDisposed());
                assertTrue(tabs.getTabs().isEmpty());
                assertTrue(metrics.getChildren().isEmpty());
                return null;
            });
            checkReleased(restored);
            var late = new AppDashboard().load();
            pending.complete(late);
            onFx(() -> {
                checkReleased(late);
                assertNull(window(MessageBox.class));
                return null;
            });
        } finally {
            onFx(dashboard::closeForm);
        }
    }

    /** Closing during a pending load suppresses any subsequent error dialog. */
    @Test
    void dashboardLateFailure() throws Exception {
        var pending = new CompletableFuture<List<DataTable>>();
        AppDashboardForm.Source source = () -> pending;
        var dashboard = onFx(() -> {
            var form = new AppDashboardForm();
            form.setup(FormContext.create(AppDashboardForm.class, FormDisplayMode.TabItem, null, source));
            assertTrue(form.closeForm());
            return form;
        });
        pending.completeExceptionally(new IllegalStateException("Late failure"));
        // Allow both JavaFX continuations to run before checking the windows.
        onFx(() -> null);
        onFx(() -> {
            assertTrue(dashboard.isDisposed());
            assertNull(window(MessageBox.class));
            return null;
        });
    }

    //  ● Policies
    /** The two simple forms inherit posting but cannot post unsaved inserts. */
    @ParameterizedTest
    @CsvSource({"StockCount,Stock Count", "JournalEntry,Journal Entry"})
    void insert(String name, String title) throws Exception {
        document = (DocumentDataModule) DataRegistry.modules().get(name).create(context);
        onFx(() -> {
            open(name, null);
            assertEquals(DataFormState.Insert, form.formState());
            assertTrue(command(form, "Post " + title).isDisabled());
            assertTrue(form.canExecute(DataFormAction.Save));
            return null;
        });
    }
    /** Checks the command veto independently of the data module's own settlement restrictions. */
    private void checkSettlements(DataForm cancellation) {
        var info = cancellation.itemPage().getDetailInfo("PaymentSettlement");
        var add = new GridCommand(GridActionType.Add, "Add", "Add", "", "", null);
        var target = new GridCommandContext(add, info.grid(), info.table());
        assertFalse(cancellation.canExecuteGridCommand(target));
        assertFalse(cancellation.itemPage().canExecute(target));
        var delete = new GridCommand(GridActionType.Delete, "Delete", "Delete", "", "", null);
        assertTrue(cancellation.canExecuteGridCommand(new GridCommandContext(delete, info.grid(), info.table())));
    }
    /** Posts a saved draft, checks read-only availability and opens the correct unsaved reversal. */
    @ParameterizedTest
    @CsvSource({"StockTrade,Stock Transaction", "CustomerReceipt,Customer Receipt", "SupplierPayment,Supplier Payment"})
    void cancellation(String name, String title) throws Exception {
        Object id = draft(name);
        String create = "Create " + title + " Cancellation";
        onFx(() -> {
            open(name, id);
            var post = command(form, "Post " + title);
            var items = ((ToolBar) form.getTop()).getItems();
            assertSame(command(form, create), items.get(items.indexOf(post) + 1));
            assertTrue(command(form, create).isDisabled());
            assertFalse(post.isDisabled());
            post.fire();
            return null;
        });
        answer("Yes");
        answer("Close");
        onFx(() -> {
            assertEquals(TradeStatus.Posted, document.status());
            assertTrue(command(form, "Post " + title).isDisabled());
            form.dataFormContext().setForceReadOnly(true);
            form.updateUi();
            assertTrue(command(form, create).isDisabled());
            form.dataFormContext().setForceReadOnly(false);
            form.updateUi();
            assertFalse(command(form, create).isDisabled());
            command(form, create).fire();
            return null;
        });
        answer("Yes");
        awaitFx(() -> window(AppFormDialog.class) != null || window(MessageBox.class) != null, create);
        onFx(() -> {
            var dialog = window(AppFormDialog.class);
            assertNotNull(dialog);
            var cancellation = (DataForm) dialog.context().form();
            boolean stock = name.equals("StockTrade");
            assertEquals(stock ? name : name + "Cancellation", cancellation.dataFormContext().registryName());
            assertEquals(DataFormState.Insert, cancellation.formState());
            assertEquals(id, cancellation.currentRow().get(stock ? "CancelsStockTradeId" : "CancelledPaymentId"));
            if (stock) {
                assertInstanceOf(StockTradeForm.class, cancellation);
                assertTrue(command(cancellation, create).isDisabled());
                assertEquals(StockTradeOperation.Issue.value(), cancellation.currentRow().get("OperationTypeId"));
            } else {
                assertTrue(command(cancellation, "Post " + title + " Cancellation").isDisabled());
                checkSettlements(cancellation);
            }
            cancellation.setModalResult(ModalResult.Cancel);
            return null;
        });
        awaitFx(() -> !form.isDisposed() && form.canExecute(DataFormAction.Refresh), "Original document refresh");
        onFx(() -> {
            assertEquals(id, document.id());
            assertEquals(TradeStatus.Posted, document.status());
            assertFalse(command(form, create).isDisabled());
            return null;
        });
    }

    //  ● Sales and purchases
    /** Saves a trade document for the sample customer or supplier. */
    private Object tradeDraft(String name) throws SQLException {
        document = (DocumentDataModule) DataRegistry.modules().get(name).create(context);
        document.insert();
        String partner = name.startsWith("Sales") ? "select PersonId from Trade where Code='DRAFT-SO-SAMPLE-001'"
                : "select Id from Person where Code='SUP-HELIOS'";
        document.currentRow().set("PersonId", store.stringResult(partner));
        document.currentRow().set("WarehouseId", store.stringResult("select Id from Warehouse where Code='WH-000001'"));
        var line = document.getTable("TradeLine").addNewRow();
        line.set("ProductId", store.stringResult("select Id from Product where Code='000001'"));
        line.set("Quantity", BigDecimal.ONE);
        line.set("UnitPrice", BigDecimal.TEN);
        return document.commit(true);
    }
    /** A detached order must ignore a late product name even when the selection has not changed. */
    @Test
    void detachedProductName() throws Exception {
        Object id = tradeDraft("SalesOrder");
        var line = onFx(() -> {
            open("SalesOrder", id);
            var grid = form.itemPage().getDetailInfo("TradeLine").grid();
            grid.getSelectionModel().select(0);
            command(form, "Edit Product Name").fire();
            return grid.getSelectionModel().getSelectedItem();
        });
        awaitFx(() -> window(InputBox.class) != null, "Product name");
        onFx(() -> {
            var name = line.get("ProductName");
            var root = window(InputBox.class).getScene().getRoot();
            ((TextInputControl) root.lookup(".text-field")).setText("Late edit");
            owner.setScene(null);
            assertSame(line, form.itemPage().getDetailInfo("TradeLine").grid().getSelectionModel().getSelectedItem());
            root.lookupAll(".button").stream().filter(Button.class::isInstance).map(Button.class::cast)
                    .filter(Button::isDefaultButton).findFirst().orElseThrow().fire();
            assertNull(window(InputBox.class));
            assertEquals(name, line.get("ProductName"));
            return null;
        });
    }
    /** Changes the source during either modal wait and checks that the continuation leaves it alone. */
    @ParameterizedTest
    @CsvSource({"false,switch", "false,reload", "false,key", "false,detach", "false,readonly", "false,close",
            "true,switch", "true,reload", "true,key", "true,detach", "true,readonly", "true,close", "true,unchanged"})
    void transformationSource(boolean draftOpen, String change) throws Exception {
        Object id = tradeDraft("SalesOrder");
        document.post();
        String other = store.stringResult("select Id from Trade where Code='DRAFT-SO-SAMPLE-001'");
        var pending = onFx(() -> {
            open("SalesOrder", id);
            return form.openTransformedDocument("SalesDeliveryNote", "Sales Delivery Note", () -> {
                assertTrue(draftOpen, "A stale confirmation must never create a draft");
                return ((SalesOrderDataModule) document).createDeliveryNote();
            });
        });
        if (draftOpen) {
            answer("Yes");
            awaitFx(() -> window(AppFormDialog.class) != null, "Delivery note");
        } else {
            awaitFx(() -> window(MessageBox.class) != null, "Confirmation");
        }
        var expected = onFx(() -> {
            var original = document.currentRow();
            switch (change) {
                case "switch" -> assertTrue(document.edit(other));
                case "reload" -> {
                    assertTrue(document.edit(id));
                    assertNotSame(original, document.currentRow());
                    assertEquals(id, document.id());
                }
                case "key" -> {
                    var colId = original.table().findColumn("Id");
                    boolean readOnly = colId.readOnly();
                    try {
                        colId.setReadOnly(false);
                        original.set("Id", UUID.randomUUID().toString());
                    } finally {
                        colId.setReadOnly(readOnly);
                    }
                    assertSame(original, document.currentRow());
                    assertNotEquals(id, document.id());
                }
                case "detach" -> owner.setScene(null);
                case "readonly" -> form.dataFormContext().setForceReadOnly(true);
                case "close" -> assertTrue(form.closeForm());
                case "unchanged" -> assertSame(original, form.currentRow());
                default -> fail(change);
            }
            var row = document.currentRow();
            if (draftOpen) {
                ((DataForm) window(AppFormDialog.class).context().form()).setModalResult(ModalResult.Cancel);
            }
            return row;
        });
        if (!draftOpen) {
            answer("Yes");
        }
        pending.toCompletableFuture().get(10, TimeUnit.SECONDS);
        if (change.equals("unchanged")) {
            assertNotSame(expected, document.currentRow());
            assertEquals(id, document.id());
        } else {
            assertSame(expected, document.currentRow());
        }
    }
    /** Opens and discards each draft so the same posted source remains available. */
    @ParameterizedTest
    @CsvSource({"Sales Order,Sales Delivery Note", "Purchase Order,Purchase Delivery Note",
            "Sales Delivery Note,Sales Return|Sales Invoice", "Purchase Delivery Note,Purchase Return|Purchase Invoice",
            "Sales Invoice,Customer Receipt|Sales Credit Note|Sales Cancellation",
            "Purchase Invoice,Supplier Payment|Purchase Credit Note|Purchase Cancellation"})
    void transformations(String title, String destinations) throws Exception {
        String name = title.replace(" ", "");
        Object id = tradeDraft(name);
        var targets = destinations.split("[|]");
        onFx(() -> {
            open(name, id);
            var items = ((ToolBar) form.getTop()).getItems();
            var post = command(form, "Post " + title);
            int index = items.indexOf(post);
            for (String target : targets) {
                var button = command(form, "Create " + target);
                assertSame(button, items.get(++index));
                assertTrue(button.isDisabled());
            }
            assertFalse(post.isDisabled());
            post.fire();
            return null;
        });
        answer("Yes");
        answer("Close");
        for (String target : targets) {
            onFx(() -> {
                assertEquals(TradeStatus.Posted, document.status());
                var button = command(form, "Create " + target);
                form.dataFormContext().setForceReadOnly(true);
                form.updateUi();
                assertTrue(button.isDisabled());
                form.dataFormContext().setForceReadOnly(false);
                form.updateUi();
                assertFalse(button.isDisabled(), target);
                button.fire();
                return null;
            });
            answer("Yes");
            awaitFx(() -> window(AppFormDialog.class) != null || window(MessageBox.class) != null, target);
            onFx(() -> {
                var dialog = window(AppFormDialog.class);
                assertNotNull(dialog, target);
                var draft = (DocumentDataForm) dialog.context().form();
                String registryName = target.replace(" ", "");
                assertEquals(registryName, draft.dataFormContext().registryName());
                assertEquals(registryName + "Form", draft.getClass().getSimpleName());
                assertEquals(DataFormState.Insert, draft.formState());
                assertTrue(command(draft, "Post " + target).isDisabled());
                if (target.equals("Customer Receipt") || target.equals("Supplier Payment")) {
                    assertEquals(document.currentRow().get("Code"), draft.currentRow().get("ExternalRef"));
                    assertEquals(1, draft.module().getTable("PaymentSettlement").rows().size());
                } else {
                    assertEquals(id, draft.currentRow().get("SourceId"));
                    assertEquals(1, draft.module().getTable("TradeLine").rows().size());
                }
                draft.setModalResult(ModalResult.Cancel);
                return null;
            });
            awaitFx(() -> form.canExecute(DataFormAction.Refresh) && id.equals(document.id()), "Source refresh");
        }
    }
}
