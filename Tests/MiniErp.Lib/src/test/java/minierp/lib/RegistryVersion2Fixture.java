/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.sql.SQLException;
import java.util.EnumSet;

import org.junit.jupiter.api.AfterEach;
import tripous.data.*;

import static org.junit.jupiter.api.Assertions.*;

/** Extends the populated SQLite fixture with version-two descriptors. */
abstract class RegistryVersion2Fixture extends RegistryVersion1Fixture {
    //  ● Fixture
    /** Uses the same complete registry as the application hosts. */
    @Override
    void registerDescriptors() {
        Registry.registerDescriptors();
    }
    /** Filters by the display code and checks the specific reference even when several movements share it. */
    void checkListLink(String name, Object id, String alias, Object linkedId, Object code) throws SQLException {
        var def = DataRegistry.modules().get(name);
        String field = alias + (name.endsWith("Balance") || name.endsWith("Movement") ? "__DocumentCode" : "__Code");
        try (var module = def.create(context)) {
            var select = def.selectList().getFirst();
            assertEquals(EnumSet.of(DataColumnType.Text), select.columnTypes().get(field), field);
            var filter = module.getListFilterDefinitions(select).get(field);
            assertEquals(DataFieldType.String, filter.filterDataType());
            var filters = new SqlFilterDefs();
            filters.add(filter.setConditionOp(ConditionOp.Equal).setValue(code));
            assertTrue(module.listSelect(select, filters) > 0, field);
            var rows = module.listTable().rows();
            for (var row : rows) {
                assertEquals(code, row.get(field), field);
            }
            var item = rows.stream().filter(row -> id.equals(row.get("Id"))).findFirst().orElseThrow();
            assertEquals(linkedId, item.get(alias + "Id"), field);
            filter.setValue("Missing reference code");
            assertEquals(0, module.listSelect(select, filters), field);
        }
    }
    /** Releases the invoice views and commercial settings. */
    @AfterEach
    void releaseSettings() {
        DataRegistry.selectViews().clear();
        DataRegistry.configProperties().clear();
    }
}
