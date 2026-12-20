/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** Transaction isolation requested by a connection or the application. */
public enum IsolationLevel {
    /** Use the application setting, or the driver default if both are unspecified. */
    Unspecified,
    ReadUncommitted,
    ReadCommitted,
    RepeatableRead,
    Serializable
}
