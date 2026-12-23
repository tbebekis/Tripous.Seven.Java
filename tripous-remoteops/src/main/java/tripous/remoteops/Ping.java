/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.remoteops;

/** Checks that the dispatcher can execute a registered operation. */
@RemoteOperationName("Ping")
public class Ping extends RemoteOperation {
    //  ● Construction
    /** Creates a connectivity check. */
    public Ping() {
    }

    //  ● Execution
    /** Returns a successful response without accessing a database. */
    @Override
    public RemoteResponse execute(RemoteRequest request) {
        return new RemoteResponse();
    }
}
