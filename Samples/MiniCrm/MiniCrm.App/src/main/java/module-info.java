/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

/** Local JavaFX host for the Mini CRM sample. */
module minicrm.app {
    requires minicrm.lib;
    requires minicrm.desktop;
    requires samples.shared;
    requires tripous.data.logging;
    requires javafx.fxml;
    requires org.xerial.sqlitejdbc;

    exports minicrm.app to javafx.graphics, tripous;
    opens minicrm.app to javafx.fxml;
}
