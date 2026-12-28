/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

/** Defines the lifecycle status of a project. */
public enum ProjectStatus {
    /** No project status is specified. */
    None(0),
    /** The project is being prepared and has not started. */
    Draft(1),
    /** The project is currently active. */
    Active(2),
    /** The project is temporarily paused. */
    Suspended(3),
    /** The project has finished successfully. */
    Completed(4),
    /** The project was cancelled before completion. */
    Cancelled(5);

    private final int value;

    //  ● Construction
    /** Associates the member with its stored value. */
    ProjectStatus(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable database value. */
    public int value() {
        return value;
    }
    /** Resolves a stored value and rejects unknown codes. */
    public static ProjectStatus fromValue(int value) {
        for (var item : values()) {
            if (item.value == value) {
                return item;
            }
        }
        throw new IllegalArgumentException("Invalid ProjectStatus value " + value);
    }
}
