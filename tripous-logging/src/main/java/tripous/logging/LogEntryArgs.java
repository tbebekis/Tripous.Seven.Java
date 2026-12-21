/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.logging;

import java.util.Objects;

/** Carries the original log entry to subscribers. */
public record LogEntryArgs(LogEntry entry) {
    //  ● Construction
    /** Creates a notification for an existing entry. */
    public LogEntryArgs {
        Objects.requireNonNull(entry, "entry");
    }
}
