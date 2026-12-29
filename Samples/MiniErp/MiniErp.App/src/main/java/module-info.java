/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

/** Local JavaFX host for the Mini ERP sample. */
module minierp.app {
    requires minierp.lib;
    requires minierp.desktop;
    requires minierp.desktop.common;
    requires samples.shared;
    requires tripous.data.logging;
    requires javafx.fxml;
    requires org.xerial.sqlitejdbc;

    exports minierp.app to javafx.graphics, tripous;
    opens minierp.app to javafx.fxml;
}
