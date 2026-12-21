/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous;

import java.util.Map;

/** Provides structured diagnostic values for exception reporting in debug mode. */
public interface IExceptionData {
    /** Returns the mutable diagnostic data attached to this exception. */
    Map<String, Object> data();
}
