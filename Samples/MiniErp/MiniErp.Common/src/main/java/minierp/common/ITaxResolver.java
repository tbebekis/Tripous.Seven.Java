/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.common;

import java.sql.SQLException;

/** Defines a tax resolver that determines the tax components of a commercial document line. */
@FunctionalInterface
public interface ITaxResolver {
    //  ● Resolution
    /** Resolves the applicable tax rules and calculates the tax result. */
    TaxResult resolve(TaxResolveArgs args) throws SQLException;
}
