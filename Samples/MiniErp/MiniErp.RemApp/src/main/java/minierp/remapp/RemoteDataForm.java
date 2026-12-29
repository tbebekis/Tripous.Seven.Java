/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.remapp;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;

import javafx.application.Platform;
import tripous.desktop.fx.DataForm;
import tripous.desktop.fx.MessageBox;

/** Displays server validation errors while keeping the current editor open. */
public class RemoteDataForm extends DataForm {
    //  ● Construction
    /** Creates a form for a remote data source. */
    public RemoteDataForm() {
    }

    //  ● Saving
    /** Handles only rejected commits and propagates transport and packet errors. */
    @Override
    protected CompletionStage<Void> executeSave() {
        return super.executeSave().exceptionallyComposeAsync(error -> {
            while (error instanceof CompletionException && error.getCause() != null)
                error = error.getCause();
            if (error instanceof RemoteCommitException)
                return MessageBox.error(error.getMessage(), this);
            return CompletableFuture.failedFuture(error);
        }, Platform::runLater);
    }
}
