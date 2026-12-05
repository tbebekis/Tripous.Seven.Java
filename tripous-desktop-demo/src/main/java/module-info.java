/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

/** JavaFX demo for the Tripous data model. */
module tripous.desktop.demo {
    requires javafx.controls;
    requires tripous.data;

    exports tripous.desktop.demo to javafx.graphics;
}
