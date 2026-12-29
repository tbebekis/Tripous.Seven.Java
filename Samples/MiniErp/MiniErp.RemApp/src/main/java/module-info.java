/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

/** Remote JavaFX desktop host for Mini ERP. */
module minierp.remapp {
    requires minierp.common;
    requires minierp.desktop.common;
    requires tripous.logging;
    requires tripous.remoteops;
    requires java.net.http;
    requires javafx.fxml;

    exports minierp.remapp to javafx.graphics, tripous;
    opens minierp.remapp to javafx.fxml, tripous, tools.jackson.databind;
}
