/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

/** Remote JavaFX desktop host for the Mini CRM sample. */
module minicrm.remapp {
    requires minicrm.desktop;
    requires minicrm.remclient;
    requires tripous.logging;
    requires javafx.fxml;

    exports minicrm.remapp to javafx.graphics, tripous;
    opens minicrm.remapp to javafx.fxml;
}
