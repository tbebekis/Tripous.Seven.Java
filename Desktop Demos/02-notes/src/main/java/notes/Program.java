/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package notes;

import javafx.application.Application;

/** Entry point for the Notes demo. */
public final class Program {
    //  ● Construction
    /** Prevents instantiation. */
    private Program() {
    }

    //  ● Startup
    /** Starts the JavaFX application. */
    public static void main(String[] args) {
        Application.launch(App.class, args);
    }
}
