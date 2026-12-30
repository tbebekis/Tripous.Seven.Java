/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.webdesk;

import tripous.UserContext;
import tripous.web.IViewToStringConverter;

/** Carries the form, renderer and current user for one render operation. */
public record WebFormProviderContext(WebFormDef form, IViewToStringConverter viewToStringConverter,
                                     UserContext userContext) {
}
