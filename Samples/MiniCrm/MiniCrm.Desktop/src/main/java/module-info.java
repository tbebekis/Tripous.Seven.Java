/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

/** Shared JavaFX workspace for the local and remote Mini CRM hosts. */
module minicrm.desktop {
    requires transitive tripous.desktop.fx;
    requires javafx.fxml;
    requires java.desktop;

    exports minicrm.desktop;
    opens minicrm.desktop to javafx.fxml;
}
