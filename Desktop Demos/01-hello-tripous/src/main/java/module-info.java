/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

/** A first Tripous desktop application without a database. */
module hellotripous {
    requires tripous.desktop.fx;
    requires javafx.fxml;

    exports hellotripous to javafx.graphics, tripous.desktop.fx, tripous, tools.jackson.databind;
    opens hellotripous to javafx.fxml;
}
