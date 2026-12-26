/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

/** A local notes application with a metadata-driven form. */
module notes {
    requires tripous.desktop.fx;
    requires javafx.fxml;
    requires java.desktop;
    requires org.xerial.sqlitejdbc;

    exports notes to javafx.graphics;
    exports notes.data to tripous, tripous.data;
    opens notes to javafx.fxml;
}
