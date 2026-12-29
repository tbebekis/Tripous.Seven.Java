/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.remapp;

/** A rejected save whose working rows remain available for correction. */
final class RemoteCommitException extends IllegalStateException {
    //  ● Construction
    /** Carries the operation's error message to the form. */
    RemoteCommitException(String message) {
        super(message);
    }
}
