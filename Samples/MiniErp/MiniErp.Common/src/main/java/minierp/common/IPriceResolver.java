/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.common;

import java.sql.SQLException;

/** Defines a price resolver that determines the unit price of a commercial document line. */
@FunctionalInterface
public interface IPriceResolver {
    //  ● Resolution
    /** Resolves the applicable product price. */
    PriceResult resolve(PriceResolveArgs args) throws SQLException;
}
