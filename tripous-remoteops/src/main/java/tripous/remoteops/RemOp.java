/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.remoteops;

import java.util.List;

/** Registers the built-in Tripous operations. */
public final class RemOp {
    private static boolean initialized;

    //  ● Construction
    /** Prevents instantiation. */
    private RemOp() {
    }

    //  ● Initialization
    /** Publishes the complete built-in set once. A failed attempt leaves the registry unchanged. */
    public static synchronized void initialize() {
        if (!initialized) {
            RemoteOperations.registerAll(List.of(Ping.class, DataModuleInitialize.class,
                    DataModuleInsert.class, DataModuleGetRowDefaults.class, DataModuleEdit.class,
                    DataModuleGetFactBoxes.class, DataModuleDelete.class, DataModuleSelectList.class,
                    DataModuleCommit.class, LookupGetList.class, LocatorGetInfo.class, LocatorExecute.class));
            initialized = true;
        }
    }
}
