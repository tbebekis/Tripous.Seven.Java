/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous;

/** Identifies the next step before the main application can open. */
public enum StartupStep {
    /** The operator must supply or confirm a database connection. */
    RequiresConnectionSetup(0),
    /** The host is preparing its database. */
    PreparingDatabase(1),
    /** The installation needs its first account. */
    RequiresFirstRun(2),
    /** The client must establish a signed-in session. */
    RequiresLogin(3),
    /** The authenticated client may open the application. */
    Ready(4);

    private final int value;

    //  ● Construction
    /** Associates the step with its C# code. */
    StartupStep(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable value shared with C#. */
    public int value() {
        return value;
    }
}
