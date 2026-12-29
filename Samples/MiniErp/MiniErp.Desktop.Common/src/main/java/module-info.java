/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

/** Shared JavaFX workspace and reports for Mini ERP. */
module minierp.desktop.common {
    requires transitive tripous.desktop.fx;
    requires javafx.fxml;
    requires java.desktop;

    exports minierp.desktop.common;
    opens minierp.desktop.common to javafx.fxml;
}
