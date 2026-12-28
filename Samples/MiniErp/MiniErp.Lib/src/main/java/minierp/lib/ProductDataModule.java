/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.sql.SQLException;
import java.util.List;
import java.util.Set;

import minierp.common.ProductUnits;
import tripous.Strings;
import tripous.data.DataModule;

/** Maintains products and validates commercial units against the edited item tree. */
public final class ProductDataModule extends DataModule {
    //  ● Construction
    /** Creates a product module for the registry. */
    public ProductDataModule() {
    }

    //  ● Commercial units
    /** Returns the current base unit and active alternate units with usable conversions. */
    public Set<String> getApplicableUnitIds() {
        return ProductUnits.getApplicableIds(currentRow(), getTable("ProductUnitOfMeasure").rows());
    }
    /** Rejects default units that do not belong to the edited product. */
    @Override
    public void checkCanCommit(boolean reselect) throws SQLException {
        super.checkCanCommit(reselect);
        var applicable = getApplicableUnitIds();
        for (String field : List.of("SalesUnitOfMeasureId", "PurchaseUnitOfMeasureId")) {
            String id = (String) currentRow().get(field);
            if (!Strings.isBlank(id) && !applicable.contains(id)) {
                String title = moduleDef().table().getField(field).title();
                throw new IllegalStateException(title + ": Select the base unit or an active alternate unit for this product.");
            }
        }
    }
}
