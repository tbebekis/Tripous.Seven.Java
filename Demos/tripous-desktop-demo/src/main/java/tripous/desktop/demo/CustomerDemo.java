/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.demo;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javafx.application.Application;
import javafx.beans.binding.Bindings;
import javafx.beans.property.SimpleLongProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.event.ActionEvent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.util.Callback;
import javafx.stage.Modality;
import tripous.data.DataColumn;
import tripous.data.DataRow;
import tripous.data.DataView;
import tripous.data.DataTable;
import tripous.data.DataTableEvent;
import tripous.data.MemTable;
import tripous.desktop.fx.Binder;
import tripous.desktop.fx.Binding;
import tripous.desktop.fx.DesktopNoteType;
import tripous.desktop.fx.Ui;

/** Demonstrates browsing and editing customers. */
public class CustomerDemo extends Application {
    private final DataColumn<Long> colId = new DataColumn<>("Id", Long.class, "ID");
    private final DataColumn<String> colName = new DataColumn<>("Name", String.class);
    private final DataColumn<Boolean> colActive = new DataColumn<>("Active", Boolean.class);
    private final DataColumn<String> colNotes = new DataColumn<>("Notes", String.class);
    private final DataColumn<Long> colCountryId = new DataColumn<>("CountryId", Long.class);
    private final DataColumn<LocalDate> colSince = new DataColumn<>("Since", LocalDate.class, "Customer since");
    private final DataColumn<BigDecimal> colCreditLimit = new DataColumn<>("CreditLimit", BigDecimal.class, "Credit limit");
    private final DataColumn<Integer> colPaymentDays = new DataColumn<>("PaymentDays", Integer.class, "Payment days");

    private final TableView<DataRow> gridCustomers = new TableView<>();
    private final TableView<DataRow> gridContacts = new TableView<>();
    private final TextField edtFilter = new TextField();
    private final TextField edtId = new TextField();
    private final TextField edtName = new TextField();
    private final TextField edtContact = new TextField();
    private final Button btnNew = new Button("New customer");
    private final Button btnDelete = new Button("Delete selected customer");
    private final Button btnEdit = new Button("Edit customer");
    private final Button btnFirst = new Button("First");
    private final Button btnPrevious = new Button("Previous");
    private final Button btnNext = new Button("Next");
    private final Button btnLast = new Button("Last");
    private final Button btnAddContact = new Button("Add contact");
    private DataView dsCustomers;
    private DataView dsContacts;
    private DataView dsCountries;
    private final DataColumn<Long> colCountryKey = new DataColumn<>("Id", Long.class);
    private final DataColumn<String> colCountryName = new DataColumn<>("Name", String.class);
    private long nextCustomerId;
    private final List<Binding> bindings = new ArrayList<>();

    //  ● Appearance
    /** Offers individual sample notifications and a combined stacking preview. */
    private MenuButton createNoteMenu() {
        var btnNotes = new MenuButton("Notifications");
        btnNotes.setId("btnNotes");
        for (var type : DesktopNoteType.values()) {
            var item = new MenuItem(type.name());
            item.setOnAction(event -> showSampleNote(type));
            btnNotes.getItems().add(item);
        }
        var all = new MenuItem("Show all four");
        all.setOnAction(event -> {
            for (var type : DesktopNoteType.values()) {
                showSampleNote(type);
            }
        });
        btnNotes.getItems().addAll(new SeparatorMenuItem(), all);
        return btnNotes;
    }
    /** Demonstrates notification types without changing customer records. */
    private void showSampleNote(DesktopNoteType type) {
        String message = switch (type) {
            case Information -> "Click a notification to keep it open.";
            case Success -> "Sample: Customer details saved.";
            case Warning -> "Sample: Unsaved changes will be lost.";
            case Error -> "Sample: A customer name is required.";
        };
        Ui.note(message, type);
    }
    /** Previews the standard themes without requiring a configuration database. */
    private HBox createHeader() {
        Ui.setSupportedThemes(Ui.standardThemes());
        var cboTheme = new ComboBox<String>();
        cboTheme.setId("cboTheme");
        cboTheme.getItems().setAll(Ui.standardThemes());
        cboTheme.setPrefWidth(145);
        cboTheme.valueProperty().addListener((source, previous, theme) -> Ui.applyTheme(theme));
        cboTheme.setValue(Ui.DARK_THEME);
        var lblTheme = new Label("Theme");
        lblTheme.setLabelFor(cboTheme);
        var lblTitle = new Label("Customers");
        lblTitle.getStyleClass().add("page-title");
        var space = new Region();
        HBox.setHgrow(space, Priority.ALWAYS);
        var header = new HBox(12, lblTitle, space, createNoteMenu(), lblTheme, cboTheme);
        header.setAlignment(Pos.CENTER_LEFT);
        return header;
    }

    //  ● Startup
    /** Creates and shows the customer form with sample data. */
    @Override
    public void start(Stage stage) {
        MemTable tblCustomers = new MemTable();
        tblCustomers.addColumn(colId);
        tblCustomers.addColumn(colName);
        tblCustomers.addColumn(colActive);
        tblCustomers.addColumn(colNotes);
        tblCustomers.addColumn(colCountryId);
        tblCustomers.addColumn(colSince);
        tblCustomers.addColumn(colCreditLimit);
        tblCustomers.addColumn(colPaymentDays);
        tblCustomers.loadObjectList(List.of(
            Map.of("Id", 1L, "Name", "Dana", "Active", true, "Notes", "Email preferred.",
                    "CountryId", 3L, "Since", LocalDate.of(2024, 5, 14),
                    "CreditLimit", new BigDecimal("1250.50"), "PaymentDays", 30),
            Map.of("Id", 2L, "Name", "Alex", "Active", false, "Notes", "Call in the afternoon.",
                    "CountryId", 1L, "Since", LocalDate.of(2025, 9, 3),
                    "CreditLimit", new BigDecimal("750.00"), "PaymentDays", 15),
            Map.of("Id", 3L, "Name", "Maria", "Active", true, "Notes", "", "CountryId", 2L)
        ));
        tblCustomers.addTableListener(event -> {
            if (event.kind() == DataTableEvent.Kind.NewRowAdding && event.row().get(colActive) == null) {
                event.row().set(colActive, true);
            }
        });
        nextCustomerId = tblCustomers.rows().stream().mapToLong(row -> row.get(colId)).max().orElse(0) + 1;
        dsCustomers = tblCustomers.dataView();

        configureCountries();
        configureGrid();
        configureContacts(tblCustomers);
        btnFirst.setOnAction(event -> dsCustomers.first());
        btnPrevious.setOnAction(event -> dsCustomers.previous());
        btnNext.setOnAction(event -> dsCustomers.next());
        btnLast.setOnAction(event -> dsCustomers.last());
        edtId.setEditable(false);
        bindings.add(Binder.bind(edtName, dsCustomers, colName));
        btnDelete.setOnAction(event -> tblCustomers.deleteRow(dsCustomers.current()));
        btnEdit.setOnAction(event -> editCustomer(stage));
        Button btnAccept = new Button("Accept changes");
        Button btnRevert = new Button("Revert changes");
        gridCustomers.setId("gridCustomers");
        gridContacts.setId("gridContacts");
        edtFilter.setId("edtFilter");
        edtName.setId("edtName");
        edtContact.setId("edtContact");
        btnNew.setId("btnNew");
        btnAddContact.setId("btnAddContact");
        btnRevert.setId("btnRevert");
        btnAccept.setOnAction(event -> tblCustomers.acceptChangesAll());
        btnRevert.setOnAction(event -> tblCustomers.rejectChangesAll());
        btnAccept.setDisable(true);
        btnRevert.setDisable(true);
        Runnable refreshChangeActions = () -> {
            boolean hasChanges = tblCustomers.hasChangesAll();
            btnAccept.setDisable(!hasChanges);
            btnRevert.setDisable(!hasChanges);
        };
        dsCustomers.addChangeListener(refreshChangeActions);
        dsContacts.addChangeListener(refreshChangeActions);
        dsCustomers.addChangeListener(this::refresh);
        refresh();

        Label lblFilter = new Label("Filter by name");
        lblFilter.setLabelFor(edtFilter);
        edtFilter.textProperty().addListener((observable, previous, text) -> filterCustomers(tblCustomers, text));
        Label lblId = new Label(colId.caption());
        lblId.setLabelFor(edtId);
        Label lblName = new Label(colName.caption());
        lblName.setLabelFor(edtName);
        btnNew.getStyleClass().add("accent");
        HBox actions = new HBox(8, btnNew, btnEdit, btnDelete, btnAccept, btnRevert);
        HBox navigation = new HBox(8, btnFirst, btnPrevious, btnNext, btnLast);
        Label lblContactName = new Label("Contact name");
        lblContactName.setLabelFor(edtContact);
        HBox contactEntry = new HBox(8, lblContactName, edtContact, btnAddContact);
        contactEntry.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(edtContact, Priority.ALWAYS);
        var name = new VBox(5, lblName, edtName);
        HBox.setHgrow(name, Priority.ALWAYS);
        edtId.setPrefColumnCount(6);
        var customer = new HBox(12, new VBox(5, lblId, edtId), name);
        var lblContacts = new Label("Contacts");
        lblContacts.getStyleClass().add("section-title");
        VBox content = new VBox(10, lblFilter, edtFilter, gridCustomers, navigation, customer,
                actions, lblContacts, gridContacts, contactEntry);
        gridCustomers.setPrefHeight(170);
        VBox.setVgrow(gridCustomers, Priority.ALWAYS);
        VBox.setVgrow(gridContacts, Priority.ALWAYS);
        VBox fields = createBoundFields();
        var lblDetails = new Label("Customer details");
        lblDetails.getStyleClass().add("section-title");
        fields.getChildren().addFirst(lblDetails);
        fields.getStyleClass().add("details");
        HBox layout = new HBox(20, content, fields);
        HBox.setHgrow(content, Priority.ALWAYS);
        var root = new VBox(16, createHeader(), layout);
        root.setPadding(new Insets(20));
        root.getStyleClass().add("customer-demo");
        VBox.setVgrow(layout, Priority.ALWAYS);
        stage.setTitle("Tripous.Seven — Customers");
        var scene = new Scene(root, 1120, 750);
        scene.getStylesheets().add(CustomerDemo.class.getResource("customers.css").toExternalForm());
        stage.setScene(scene);
        Ui.setMainWindow(stage);
        stage.addEventHandler(javafx.stage.WindowEvent.WINDOW_HIDDEN, event -> {
            if (Ui.mainWindow() == stage) {
                Ui.setMainWindow(null);
            }
        });
        stage.show();
    }

    //  ● Modal editing
    /** Edits a temporary customer row and copies its values back only on OK. */
    private void editCustomer(Stage owner) {
        DataRow customer = dsCustomers.current();
        if (customer == null) {
            return;
        }
        DataTable tblDraft = customer.table().clone();
        tblDraft.loadObjectList(List.of(customer.toObject()));
        TextField edtDraftName = new TextField();
        TextArea edtDraftNotes = new TextArea();
        edtDraftNotes.setPrefRowCount(4);
        Label lblDraftName = new Label(colName.caption());
        lblDraftName.setLabelFor(edtDraftName);
        Label lblDraftNotes = new Label(colNotes.caption());
        lblDraftNotes.setLabelFor(edtDraftNotes);
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Edit customer");
        dialog.initOwner(owner);
        dialog.initModality(Modality.WINDOW_MODAL);
        var pane = dialog.getDialogPane();
        pane.setContent(new VBox(8, lblDraftName, edtDraftName, lblDraftNotes, edtDraftNotes));
        pane.getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        Button btnCancel = (Button) pane.lookupButton(ButtonType.CANCEL);
        pane.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                event.consume();
                btnCancel.fire();
            }
        });

        try (DataView DS = tblDraft.createDataView();
             Binding nameBinding = Binder.bind(edtDraftName, DS, colName);
             Binding notesBinding = Binder.bind(edtDraftNotes, DS, colNotes)) {
            pane.lookupButton(ButtonType.OK).addEventFilter(ActionEvent.ACTION, event -> {
                nameBinding.applyPendingEdit();
                notesBinding.applyPendingEdit();
            });
            dialog.setOnShown(event -> edtDraftName.requestFocus());
            if (dialog.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK) {
                DataRow draft = DS.current();
                Map<String, Object> values = new LinkedHashMap<>();
                values.put(colName.name(), draft.get(colName));
                values.put(colNotes.name(), draft.get(colNotes));
                customer.fromObject(values);
            }
        }
    }

    //  ● Bound customer fields
    /** Creates the country lookup used by the grid and the form. */
    private void configureCountries() {
        DataTable tblCountries = new DataTable();
        tblCountries.addColumn(colCountryKey);
        tblCountries.addColumn(colCountryName);
        tblCountries.loadRow(3L, "Greece");
        tblCountries.loadRow(1L, "Italy");
        tblCountries.loadRow(2L, "Spain");
        dsCountries = tblCountries.createDataView();
    }
    /** Creates the customer editors and two lookup controls for the same country. */
    private VBox createBoundFields() {
        CheckBox chActive = new CheckBox(colActive.caption());
        TextArea edtNotes = new TextArea();
        edtNotes.setWrapText(true);
        edtNotes.setPrefRowCount(4);
        Label lblNotes = new Label("Notes (Shift+Enter for a new line)");
        lblNotes.setWrapText(true);
        lblNotes.setLabelFor(edtNotes);
        ComboBox<DataRow> cboCountry = new ComboBox<>();
        Label lblCountry = new Label("Country");
        lblCountry.setLabelFor(cboCountry);
        ListView<DataRow> lboCountries = new ListView<>();
        lboCountries.setPrefHeight(120);
        Label lblCountries = new Label("Country list");
        lblCountries.setLabelFor(lboCountries);
        DatePicker edtSince = new DatePicker();
        Label lblSince = new Label(colSince.caption());
        lblSince.setLabelFor(edtSince);
        TextField edtCreditLimit = new TextField();
        Label lblCreditLimit = new Label(colCreditLimit.caption());
        lblCreditLimit.setLabelFor(edtCreditLimit);
        TextField edtPaymentDays = new TextField();
        Label lblPaymentDays = new Label(colPaymentDays.caption());
        lblPaymentDays.setLabelFor(edtPaymentDays);

        bindings.add(Binder.bind(chActive, dsCustomers, colActive));
        bindings.add(Binder.bind(edtNotes, dsCustomers, colNotes));
        bindings.add(Binder.bind(cboCountry, dsCustomers, colCountryId, dsCountries, colCountryKey, colCountryName));
        bindings.add(Binder.bind(lboCountries, dsCustomers, colCountryId, dsCountries, colCountryKey, colCountryName));
        bindings.add(Binder.bind(edtSince, dsCustomers, colSince));
        Locale applicationLocale = Locale.getDefault(Locale.Category.FORMAT);
        bindings.add(Binder.bindNumber(edtCreditLimit, dsCustomers, colCreditLimit, applicationLocale));
        bindings.add(Binder.bindNumber(edtPaymentDays, dsCustomers, colPaymentDays, applicationLocale));

        HBox numbers = new HBox(8, new VBox(4, lblCreditLimit, edtCreditLimit),
                new VBox(4, lblPaymentDays, edtPaymentDays));
        VBox fields = new VBox(8, chActive, lblNotes, edtNotes, lblCountry, cboCountry, lblCountries, lboCountries,
                lblSince, edtSince, numbers);
        fields.setPrefWidth(295);
        cboCountry.setMaxWidth(Double.MAX_VALUE);
        edtSince.setMaxWidth(Double.MAX_VALUE);
        VBox.setVgrow(lboCountries, Priority.ALWAYS);
        return fields;
    }

    //  ● Master-detail demo
    /** Shows only the contacts of the current customer. */
    private void configureContacts(MemTable tblCustomers) {
        MemTable tblContacts = new MemTable();
        DataColumn<Long> colCustomerId = new DataColumn<>("CustomerId", Long.class);
        DataColumn<String> colContact = new DataColumn<>("Contact", String.class);
        tblContacts.addColumn(colCustomerId);
        tblContacts.addColumn(colContact);
        tblContacts.loadRow(1L, "Dana — Sales");
        tblContacts.loadRow(1L, "Dana — Support");
        tblContacts.loadRow(2L, "Alex — Sales");
        tblCustomers.details().add(tblContacts, colId, colCustomerId);
        tblCustomers.setDetailsActive(true);
        dsContacts = tblContacts.dataView();
        dsCustomers.addPositionListener(change -> {
            if (change.previousRow() != change.row()) {
                edtContact.clear();
            }
        });
        btnAddContact.disableProperty().bind(Bindings.createBooleanBinding(
                () -> edtContact.isDisabled() || edtContact.getText().isBlank(),
                edtContact.disabledProperty(), edtContact.textProperty()));
        btnAddContact.setOnAction(event -> {
            DataRow row = dsContacts.addRow(Map.of(colContact.name(), edtContact.getText().strip()));
            edtContact.clear();
            dsContacts.select(row);
        });
        edtContact.setOnAction(event -> btnAddContact.fire());

        gridContacts.setPrefHeight(160);
        gridContacts.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        bindings.add(Binder.bind(gridContacts, dsContacts, true));
    }

    //  ● Filtering
    /** Filters customers by a case-insensitive substring of their name. */
    private void filterCustomers(MemTable tblCustomers, String text) {
        String query = text == null ? "" : text.strip();
        tblCustomers.setUserRowFilter(query.isEmpty() ? "" : "Name LIKE '%" + DataView.escapeLikeValue(query) + "%'");
    }

    //  ● Customer insertion
    /** Adds a customer and opens the name cell for entry. */
    private void addCustomer(TableColumn<DataRow, String> colGridName) {
        edtFilter.clear();
        DataRow row = dsCustomers.addRow(Map.of(colId.name(), nextCustomerId));
        nextCustomerId++;
        dsCustomers.select(row);
        int index = gridCustomers.getItems().indexOf(row);
        gridCustomers.getSelectionModel().clearAndSelect(index, colGridName);
        gridCustomers.scrollTo(index);
        gridCustomers.scrollToColumn(colGridName);
        gridCustomers.requestFocus();
        gridCustomers.edit(index, colGridName);
    }
    /** Handles Ctrl+Plus on the grid, including the numeric keypad. */
    private void handleNewCustomerShortcut(KeyEvent event) {
        if (!gridCustomers.isFocused() || !event.isControlDown() || event.isAltDown() || event.isMetaDown()
                || btnNew.isDisabled()) {
            return;
        }
        KeyCode code = event.getCode();
        if (code == KeyCode.PLUS || code == KeyCode.ADD || code == KeyCode.EQUALS && event.isShiftDown()) {
            event.consume();
            btnNew.fire();
        }
    }

    //  ● Grid binding
    /** Connects grid columns, sorting, editing, and selection to the data source. */
    private void configureGrid() {
        gridCustomers.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        Locale applicationLocale = Locale.getDefault(Locale.Category.FORMAT);
        TableColumn<DataRow, Number> colGridId = new TableColumn<>(colId.caption());
        colGridId.setCellValueFactory(cell -> new SimpleLongProperty(cell.getValue().get(colId)));
        colGridId.setEditable(false);

        TableColumn<DataRow, String> colGridName = new TableColumn<>(colName.caption());
        colGridName.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().get(colName)));
        colGridName.setCellFactory(Binder.textCell());
        colGridName.setOnEditCommit(event -> event.getRowValue().set(colName, event.getNewValue()));
        colGridName.setPrefWidth(125);

        TableColumn<DataRow, Long> colGridCountry = new TableColumn<>("Country");
        colGridCountry.setCellValueFactory(cell -> new SimpleObjectProperty<>(cell.getValue().get(colCountryId)));
        colGridCountry.setCellFactory(Binder.lookupCell(dsCountries, colCountryKey, colCountryName));
        colGridCountry.setComparator(Binder.lookupComparator(dsCountries, colCountryKey, colCountryName, applicationLocale));
        colGridCountry.setOnEditCommit(event -> event.getRowValue().set(colCountryId, event.getNewValue()));
        colGridCountry.setPrefWidth(110);

        gridCustomers.getColumns().add(colGridId);
        gridCustomers.getColumns().add(colGridName);
        gridCustomers.getColumns().add(colGridCountry);
        addGridEditorColumn(colSince, Binder.dateCell(applicationLocale));
        addGridEditorColumn(colCreditLimit, Binder.numberCell(colCreditLimit.type(), applicationLocale));
        addGridEditorColumn(colPaymentDays, Binder.numberCell(colPaymentDays.type(), applicationLocale));
        TableColumn<DataRow, Boolean> colGridActive = Binder.booleanColumn(colActive);
        colGridActive.setPrefWidth(64);
        gridCustomers.getColumns().add(colGridActive);
        gridCustomers.setEditable(true);
        bindings.add(Binder.bind(gridCustomers, dsCustomers, false));
        btnNew.disableProperty().bind(gridCustomers.editingCellProperty().isNotNull());
        btnNew.setOnAction(event -> addCustomer(colGridName));
        gridCustomers.addEventFilter(KeyEvent.KEY_PRESSED, this::handleNewCustomerShortcut);
    }
    /** Adds a typed column whose editor writes accepted values to the customer row. */
    private <T> void addGridEditorColumn(DataColumn<T> col,
            Callback<TableColumn<DataRow, T>, TableCell<DataRow, T>> editor) {
        TableColumn<DataRow, T> gridColumn = new TableColumn<>(col.caption());
        gridColumn.setCellValueFactory(cell -> new SimpleObjectProperty<>(cell.getValue().get(col)));
        gridColumn.setCellFactory(editor);
        gridColumn.setOnEditCommit(event -> event.getRowValue().set(col, event.getNewValue()));
        gridColumn.setPrefWidth(col == colSince ? 144 : col == colPaymentDays ? 128 : 105);
        gridCustomers.getColumns().add(gridColumn);
    }
    /** Updates the current customer ID and the form's navigation controls. */
    private void refresh() {
        DataRow row = dsCustomers.current();
        edtId.setText(row == null ? "" : row.get(colId).toString());
        edtContact.setDisable(row == null);
        btnDelete.setDisable(row == null);
        btnEdit.setDisable(row == null);
        btnFirst.setDisable(!dsCustomers.canFirst());
        btnPrevious.setDisable(!dsCustomers.canPrevious());
        btnNext.setDisable(!dsCustomers.canNext());
        btnLast.setDisable(!dsCustomers.canLast());
    }

    //  ● Shutdown
    /** Releases the data source when the application stops. */
    @Override
    public void stop() {
        bindings.forEach(Binding::close);
        if (dsCountries != null) {
            dsCountries.close();
        }
        if (dsContacts != null) {
            dsContacts.table().close();
        }
        if (dsCustomers != null) {
            dsCustomers.table().close();
        }
    }
}
