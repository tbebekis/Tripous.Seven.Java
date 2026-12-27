/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.webapi;

/** Entry point for the Mini CRM HTTPS service. */
public final class Program {
    //  ● Construction
    /** Prevents instantiation. */
    private Program() {
    }

    //  ● Startup
    /** Starts the embedded server using the selected Spring environment. */
    public static void main(String[] args) {
        AppHost.run(args);
    }
}
