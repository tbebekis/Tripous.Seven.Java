/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

/** JavaFX binding for the Tripous data model. */
module tripous.desktop.fx {
    requires java.desktop;
    requires tripous;
    requires transitive javafx.controls;
    requires jfx.incubator.richtext;
    requires transitive tripous.data;

    exports tripous.desktop.fx;
}
