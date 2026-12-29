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
import java.util.List;
import java.util.UUID;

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
    /** Checks list labels and item keys independently for every audit role on one document. */
    void checkAuditUsers(String name, Object id) throws SQLException {
        var def = DataRegistry.modules().get(name);
        var accounts = new AppUserAccounts(Db.connections().get(def.connectionName()));
        var fields = name.equals("StockCount") ? List.of("CreatedBy", "ModifiedBy")
                : List.of("CreatedBy", "ModifiedBy", "PostedBy", "CancelledBy");
        var store = store();
        var select = def.selectList().getFirst();
        try (var module = def.create(context)) {
            for (String field : fields) {
                String update = "update " + def.table().name() + " set " + field + "=:Actor where Id=:Id";
                if (!field.equals("CreatedBy")) {
                    assertEquals(1, store.execSql(update, new SqlParams().add("Actor", null).add("Id", id)));
                    assertEquals(1, module.listSelect(select));
                    assertTrue(module.listTable().rows().getFirst().isNull(field), field);
                }
                String user = "user" + field;
                accounts.createUser(context, user, "Full name for " + field, UUID.randomUUID() + "Aa1!");
                String actor = store.stringResult("select Id from " + DbConfig.sysAppUserTableName()
                        + " where UserName=:Login", null, new SqlParams().add("Login", user));
                assertEquals(1, store.execSql(update, new SqlParams().add("Actor", actor).add("Id", id)));
                assertEquals(EnumSet.of(DataColumnType.Text), select.columnTypes().get(field));
                var filter = module.getListFilterDefinitions(select).get(field);
                assertEquals(DataFieldType.String, filter.filterDataType());
                var filters = new SqlFilterDefs();
                filters.add(filter.setConditionOp(ConditionOp.Equal).setValue(user));
                assertEquals(1, module.listSelect(select, filters), field);
                var row = module.listTable().rows().getFirst();
                assertEquals(id, row.get("Id"));
                assertEquals(user, row.get(field), field);
                filter.setValue(actor);
                assertEquals(0, module.listSelect(select, filters), field);
            }
            assertTrue(module.edit(id));
            for (String field : fields) {
                String actor = store.stringResult("select " + field + " from " + def.table().name()
                        + " where Id=:Id", null, new SqlParams().add("Id", id));
                assertNotNull(actor);
                assertEquals(actor, module.currentRow().get(field), field);
            }
        }
    }
    /** Releases the invoice views and commercial settings. */
    @AfterEach
    void releaseSettings() {
        DataRegistry.selectViews().clear();
        DataRegistry.configProperties().clear();
    }
}
