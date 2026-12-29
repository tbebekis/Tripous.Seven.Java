/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.remapp;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HexFormat;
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
import minierp.common.ProductUnits;
import tripous.Sys;
import tripous.data.DataRow;
import tripous.data.LookupItem;
import tripous.desktop.fx.*;

/** Edits product-specific commercial units and image attachments in the remote product working tables. */
public final class RemoteProductForm extends RemoteDataForm {
    private static final int maxImageBytes = 8 * 1024 * 1024;
    private static final LookupItem baseUnit = new LookupItem(null, "Use Base Unit", true);
    private Subscription unitEditors = Subscription.EMPTY;
    private MenuItem mnuAddImage;
    private MenuItem mnuPreviewImage;

    //  ● Commercial units
    /** Filters a private list without changing the lookup source or posting a selection. */
    private void refreshUnitChoices(FieldBinding<?> binding, ComboBox<LookupItem> cboUnit) {
        var tblUnits = dataFormContext().dataSource().getTable("ProductUnitOfMeasure");
        var units = ProductUnits.getApplicableIds(currentRow(), tblUnits.rows());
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
        String selected = (String) currentRow().get(binding.fieldName());
        binding.runRefreshing(() -> {
            cboUnit.getItems().setAll(choices);
            cboUnit.setValue(choices.stream().filter(item -> Sys.isSameText((String) item.value(), selected))
                    .findFirst().orElse(null));
        });
    }
    /** Reapplies the local filter after the lookup binding restores its full list. */
    private void connectUnitEditor(FieldBinding<?> binding, ComboBox<LookupItem> cboUnit) {
        Runnable refresh = () -> refreshUnitChoices(binding, cboUnit);
        cboUnit.setOnShowing(event -> refresh.run());
        var items = cboUnit.getItems();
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
        unitEditors = unitEditors.and(subscription).and(() -> cboUnit.setOnShowing(null));
    }
    /** Both commercial unit fields are bound as lookup item combo boxes. */
    @SuppressWarnings("unchecked")
    private void refreshUnits(boolean connect) {
        if (isDisposed() || isInListState() || currentRow() == null) {
            return;
        }
        for (var binder : itemPage.binders()) {
            for (var binding : binder.fieldBindings()) {
                if (("SalesUnitOfMeasureId".equalsIgnoreCase(binding.fieldName())
                        || "PurchaseUnitOfMeasureId".equalsIgnoreCase(binding.fieldName()))
                        && binding.control() instanceof ComboBox<?> combo && binding.lookupSource() != null) {
                    var cboUnit = (ComboBox<LookupItem>) combo;
                    if (connect) {
                        connectUnitEditor(binding, cboUnit);
                    }
                    refreshUnitChoices(binding, cboUnit);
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
    /** Ignores completed file reads after the form or its owner has closed. */
    private boolean hasOwner() {
        return !isDisposed() && !isClosing() && getScene() != null
                && getScene().getWindow() != null && getScene().getWindow().isShowing();
    }
    /** Allows new images only on an editable product. */
    private boolean canAddImage() {
        return !isDisposed() && !isClosing() && isEditableForm()
                && (formState() == DataFormState.Insert || formState() == DataFormState.Edit) && currentRow() != null;
    }
    /** Derives the image name without splitting a surrogate pair at the field limit. */
    private static String imageName(Path path) {
        String name = path.getFileName().toString();
        int dot = name.lastIndexOf('.');
        int length = Math.min(dot > 0 ? dot : name.length(), 96);
        if (length > 0 && Character.isHighSurrogate(name.charAt(length - 1)))
            length--;
        return name.substring(0, length);
    }
    /** Validates the file before requesting defaults for the captured product. */
    CompletionStage<Void> addImage(DataRow product, Path path) {
        return CompletableFuture.supplyAsync(() -> readImage(path)).thenComposeAsync(bytes -> {
            if (!hasOwner() || !canAddImage() || product != currentRow())
                return CompletableFuture.completedStage(null);
            var source = dataFormContext().dataSource();
            var tblImages = source.getTable("ProductImage");
            return source.addDetailAsync(tblImages).thenAccept(row -> {
                row.set("Name", imageName(path));
                row.set("ImageBlob", bytes);
                tblImages.setCurrentRow(row);
            });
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
        if (isInListState() || isDisposed()) {
            return null;
        }
        var row = dataFormContext().dataSource().getTable("ProductImage").currentRow();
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
        var loader = new FXMLLoader(RemoteProductForm.class.getResource("ProductImage.fxml"));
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
                hasOwner() && selectedImage() == bytes
                        ? showPreview(image) : CompletableFuture.completedStage(null), Platform::runLater);
    }
    /** Reports file and decoding failures through the form's owner. */
    private CompletionStage<Void> showError(Throwable failure) {
        var cause = failure instanceof CompletionException ? failure.getCause() : failure;
        return hasOwner() ? MessageBox.error(cause.getMessage(), this) : CompletableFuture.completedStage(null);
    }

    //  ● Construction
    /** Creates the product editor for the remote desktop registry. */
    public RemoteProductForm() {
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
                () -> DesktopExceptionHandler.observe(runHomeAction(this::addImage)
                        .exceptionallyComposeAsync(this::showError, Platform::runLater)));
        mnuPreviewImage = MenuExtensions.addMenuItem(menu.getItems(), "Preview Product Image",
                () -> DesktopExceptionHandler.observe(runHomeAction(this::previewImage)
                        .exceptionallyComposeAsync(this::showError, Platform::runLater)));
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
