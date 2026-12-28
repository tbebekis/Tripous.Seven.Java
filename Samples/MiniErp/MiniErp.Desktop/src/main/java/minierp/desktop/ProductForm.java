/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.desktop;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;

import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Scene;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.StackPane;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.util.Subscription;
import minierp.lib.ProductDataModule;
import tripous.data.DataRow;
import tripous.data.LookupItem;
import tripous.desktop.fx.*;

/** Edits product-specific commercial units and manages product image attachments. */
public final class ProductForm extends AppDataForm {
    private static final int maxImageBytes = 8 * 1024 * 1024;
    private static final LookupItem baseUnit = new LookupItem(null, "Use Base Unit", true);
    private Subscription unitEditors = Subscription.EMPTY;
    private MenuItem mnuAddImage;
    private MenuItem mnuPreviewImage;

    //  ● Commercial units
    /** Filters a private list without changing the lookup source or posting a selection. */
    private void refreshUnitChoices(FieldBinding<?> binding, ComboBox<LookupItem> box, ProductDataModule product) {
        var units = product.getApplicableUnitIds();
        var choices = new ArrayList<LookupItem>();
        choices.add(baseUnit);
        try {
            for (var item : binding.lookupSource().getList()) {
                if (!item.isNullItem() && item.value() instanceof String id && units.contains(id)) {
                    choices.add(item);
                }
            }
        } catch (SQLException failure) {
            throw new TripousDesktopException(failure);
        }
        Object selected = currentRow().get(binding.fieldName());
        binding.runRefreshing(() -> {
            box.getItems().setAll(choices);
            box.setValue(choices.stream().filter(item -> Objects.equals(item.value(), selected)).findFirst().orElse(null));
        });
    }
    /** Reapplies the local filter after the lookup binding restores its full list. */
    private void connectUnitEditor(FieldBinding<?> binding, ComboBox<LookupItem> box, ProductDataModule product) {
        Runnable refresh = () -> refreshUnitChoices(binding, box, product);
        box.setOnShowing(event -> refresh.run());
        var items = box.getItems();
        var subscription = items.subscribe(() -> {
            if (items.isEmpty() || items.getFirst() != baseUnit) {
                // Wait for the binding to finish replacing the items and matching the current key.
                Platform.runLater(() -> {
                    if (!isDisposed() && !isInListState() && currentRow() != null
                            && (items.isEmpty() || items.getFirst() != baseUnit)) {
                        refresh.run();
                    }
                });
            }
        });
        unitEditors = unitEditors.and(subscription).and(() -> box.setOnShowing(null));
    }
    /** Both commercial unit fields are bound as lookup item combo boxes. */
    @SuppressWarnings("unchecked")
    private void refreshUnits(boolean connect) {
        if (isDisposed() || isInListState() || !(module() instanceof ProductDataModule product) || currentRow() == null) {
            return;
        }
        for (var binder : itemPage.binders()) {
            for (var binding : binder.fieldBindings()) {
                if (("SalesUnitOfMeasureId".equals(binding.fieldName()) || "PurchaseUnitOfMeasureId".equals(binding.fieldName()))
                        && binding.control() instanceof ComboBox<?> combo && binding.lookupSource() != null) {
                    var box = (ComboBox<LookupItem>) combo;
                    if (connect) {
                        connectUnitEditor(binding, box, product);
                    }
                    refreshUnitChoices(binding, box, product);
                }
            }
        }
    }
    /** Initializes the choices when entering the item panel. */
    @Override
    protected void formStateChanged() {
        super.formStateChanged();
        unitEditors.unsubscribe();
        unitEditors = Subscription.EMPTY;
        refreshUnits(true);
    }
    /** Restores the filtered choices after the base form refreshes the lookup bindings. */
    @Override
    protected void executed(DataFormAction action) {
        super.executed(action);
        refreshUnits(false);
    }
    /** Releases editor callbacks before the page detaches its bindings. */
    @Override
    protected void closed() {
        unitEditors.unsubscribe();
        unitEditors = Subscription.EMPTY;
        super.closed();
    }

    //  ● Image files
    /** Checks the actual format and decodes a bounded preview while retaining the original bytes. */
    private static Image decodeImage(byte[] bytes) {
        String signature = HexFormat.of().formatHex(bytes, 0, Math.min(bytes.length, 8));
        if (!signature.equals("89504e470d0a1a0a") && !signature.startsWith("ffd8ff")) {
            throw new TripousDesktopException("Choose a PNG or JPEG image.");
        }
        var image = new Image(new ByteArrayInputStream(bytes), 720, 540, true, true);
        if (image.isError()) {
            throw new TripousDesktopException("Cannot decode the product image.", image.getException());
        }
        return image;
    }
    /** Bounds the read even if the file grows after selection. */
    private static byte[] readImage(Path path) {
        try (var stream = Files.newInputStream(path)) {
            byte[] bytes = stream.readNBytes(maxImageBytes + 1);
            if (bytes.length == 0 || bytes.length > maxImageBytes) {
                throw new TripousDesktopException("Choose a PNG or JPEG image up to 8 MB.");
            }
            decodeImage(bytes);
            return bytes;
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
    /** Allows new images only on an editable product. */
    private boolean canAddImage() {
        return !isDisposed() && !isClosing() && isEditableForm()
                && (formState() == DataFormState.Insert || formState() == DataFormState.Edit) && currentRow() != null;
    }
    /** Reads in the background and attaches only to the same product on the JavaFX thread. */
    CompletionStage<Void> addImage(DataRow product, Path path) {
        return CompletableFuture.supplyAsync(() -> readImage(path)).thenAcceptAsync(bytes -> {
            if (!canAddImage() || product != currentRow()) {
                return;
            }
            String name = path.getFileName().toString();
            int dot = name.lastIndexOf('.');
            if (dot > 0) {
                name = name.substring(0, dot);
            }
            var tblImages = module().getTable("ProductImage");
            var row = tblImages.newRow();
            int length = Math.min(name.length(), 96);
            if (length > 0 && Character.isHighSurrogate(name.charAt(length - 1))) {
                length--;
            }
            row.set("Name", name.substring(0, length));
            row.set("ImageBlob", bytes);
            tblImages.addRow(row);
        }, Platform::runLater);
    }
    /** Captures the product before opening the native picker. */
    private CompletionStage<Void> addImage() {
        if (!canAddImage()) {
            return CompletableFuture.completedStage(null);
        }
        var product = currentRow();
        return Ui.openFileDialog(this, "png", "jpg", "jpeg").thenCompose(file ->
                file == null || file.isEmpty() ? CompletableFuture.completedStage(null) : addImage(product, Path.of(file)));
    }
    /** Returns the current image outside the product list, including in read-only forms. */
    private byte[] selectedImage() {
        if (isInListState() || module() == null) {
            return null;
        }
        var row = module().getTable("ProductImage").currentRow();
        return row != null && row.get("ImageBlob") instanceof byte[] bytes && bytes.length > 0 ? bytes : null;
    }

    //  ● Preview
    /** Opens the image with its original proportions and completes when the window closes. */
    private CompletionStage<Void> showPreview(Image image) {
        var owner = Ui.getOwnerWindow(this);
        var dialog = new Stage();
        dialog.initOwner(owner);
        dialog.initModality(owner == null ? Modality.APPLICATION_MODAL : Modality.WINDOW_MODAL);
        dialog.setTitle("Product Image");
        var loader = new FXMLLoader(ProductForm.class.getResource("ProductImage.fxml"));
        try {
            StackPane pane = loader.load();
            var view = (ImageView) loader.getNamespace().get("imageView");
            view.setImage(image);
            view.fitWidthProperty().bind(pane.widthProperty().subtract(24));
            view.fitHeightProperty().bind(pane.heightProperty().subtract(24));
            dialog.setScene(new Scene(pane));
        } catch (IOException failure) {
            return CompletableFuture.failedStage(failure);
        }
        dialog.setWidth(owner == null ? 720 : Math.min(720, owner.getWidth()));
        dialog.setHeight(owner == null ? 540 : Math.min(540, owner.getHeight()));
        if (owner != null) {
            dialog.setX(owner.getX() + (owner.getWidth() - dialog.getWidth()) / 2);
            dialog.setY(owner.getY() + (owner.getHeight() - dialog.getHeight()) / 2);
        }
        var closed = new CompletableFuture<Void>();
        dialog.setOnHidden(event -> closed.complete(null));
        dialog.show();
        return closed;
    }
    /** Discards a delayed preview if the selected image has changed. */
    private CompletionStage<Void> previewImage() {
        byte[] bytes = selectedImage();
        if (bytes == null) {
            return CompletableFuture.completedStage(null);
        }
        return CompletableFuture.supplyAsync(() -> decodeImage(bytes)).thenComposeAsync(image ->
                !isDisposed() && !isClosing() && selectedImage() == bytes
                        ? showPreview(image) : CompletableFuture.completedStage(null), Platform::runLater);
    }
    /** Reports file and decoding failures through the form's owner. */
    private CompletionStage<Void> showError(Throwable failure) {
        var cause = failure instanceof CompletionException ? failure.getCause() : failure;
        return isDisposed() ? CompletableFuture.failedStage(failure) : MessageBox.error(cause.getMessage(), this);
    }

    //  ● Home menu
    /** Preserves the standard commands and adds image management. */
    @Override
    protected ContextMenu createHomeMenu() {
        var menu = super.createHomeMenu();
        if (menu == null) {
            menu = new ContextMenu();
        }
        mnuAddImage = MenuExtensions.addMenuItem(menu.getItems(), "Add Product Image",
                () -> DesktopExceptionHandler.observe(runHomeAction(this::addImage).exceptionallyComposeAsync(this::showError, Platform::runLater)));
        mnuPreviewImage = MenuExtensions.addMenuItem(menu.getItems(), "Preview Product Image",
                () -> DesktopExceptionHandler.observe(runHomeAction(this::previewImage).exceptionallyComposeAsync(this::showError, Platform::runLater)));
        return menu;
    }
    /** Evaluates both commands at menu opening time. */
    @Override
    protected void updateHomeMenuItems() {
        super.updateHomeMenuItems();
        mnuAddImage.setDisable(!canAddImage());
        mnuPreviewImage.setDisable(selectedImage() == null);
    }
}
