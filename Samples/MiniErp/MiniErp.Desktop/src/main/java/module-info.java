/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

/** JavaFX forms for Mini ERP. */
module minierp.desktop {
    requires transitive minierp.lib;
    requires transitive tripous.desktop.fx;
    requires javafx.fxml;
    requires java.desktop;

    exports minierp.desktop;
    opens minierp.desktop to javafx.fxml;
}
