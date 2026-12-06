/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import org.junit.jupiter.api.Test;
import tripous.data.DataSet;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;

/** Tests table membership through the public data-set API. */
class DataSetTest {
    //  ● Table membership
    /** Adding a table to another data set transfers its membership. */
    @Test
    void transfersTableBetweenDataSets() {
        var first = new DataSet();
        var second = new DataSet();
        var tbl = first.AddTable("Customers");

        assertSame(tbl, second.AddTable(tbl));
        assertFalse(first.ContainsTable(tbl));
        assertSame(tbl, second.FindTable("customers"));
        assertSame(second, tbl.dataSet());
    }
}
