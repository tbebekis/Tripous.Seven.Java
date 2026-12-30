/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.webdesk;

import tripous.UserContext;
import tripous.web.WebController;

/** Carries the controller and user of the current WebDesk request. */
public record AjaxOperationContext(WebController controller, UserContext userContext) {
}
