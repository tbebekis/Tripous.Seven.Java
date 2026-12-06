/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.demo;

import javafx.application.Application;

/** Entry point for launching the demo from the IDE or Maven. */
public final class CustomerDemoLauncher {
    //  ● Construction
    /** Prevents creation of launcher instances. */
    private CustomerDemoLauncher() {
    }

    //  ● Entry point
    /** Starts the customer demo and passes through the command-line arguments. */
    public static void main(String[] args) {
        Application.launch(CustomerDemo.class, args);
    }
}
