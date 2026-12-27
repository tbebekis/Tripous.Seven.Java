/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

/** A local password manager for disposable demo data. */
module passwordmanager {
    requires tripous.desktop.fx;
    requires javafx.fxml;
    requires java.desktop;
    requires org.xerial.sqlitejdbc;

    exports passwordmanager to javafx.graphics;
    opens passwordmanager to javafx.fxml;
    exports passwordmanager.data to tripous, tripous.data;
    opens passwordmanager.services to tripous, tools.jackson.databind;
}
