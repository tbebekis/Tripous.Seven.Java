/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

/** A local todo application with a metadata-driven form. */
module todo {
    requires tripous.desktop.fx;
    requires javafx.fxml;
    requires java.desktop;
    requires org.xerial.sqlitejdbc;

    exports todo to javafx.graphics, tripous, tripous.desktop.fx;
    exports todo.data to tripous, tripous.data;
    opens todo to javafx.fxml;
}
