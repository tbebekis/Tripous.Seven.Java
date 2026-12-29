/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.UUID;

import minierp.lib.Registry;
import minierp.lib.SampleData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.UserContext;
import tripous.data.*;
import tripous.desktop.fx.*;

import static org.junit.jupiter.api.Assertions.*;

/** Checks the actual list headers produced by the desktop sample registries. */
class SampleListHeadersTest extends FxTest {
    /** Uses the same binding and default ID visibility as a list page. */
    private static class ListForm extends DataForm {
        //  ● List headers
        /** Checks the visible headers after applying the SELECT and field metadata. */
        void checkHeaders(DataModule module, SelectDef select) {
            var def = module.moduleDef();
            try (var binder = GridBinder.bindGrid(grid, module.listTable().dataView(), select, def.table())) {
                setIdColumnsVisible(false);
                var titles = new HashSet<String>();
                for (var column : grid.getVisibleLeafColumns()) {
                    assertTrue(titles.add(column.getText()), def.name() + " - " + column.getText());
                }
                if (def.name().equals("StockMovement")) {
                    assertTrue(titles.contains("Recorded Unit"));
                    assertTrue(titles.contains("Current Unit"));
                    assertEquals("Recorded Unit", select.filterDefs().get("UnitOfMeasureName").title());
                    assertEquals("Current Unit", select.filterDefs().get("UnitOfMeasure__Name").title());
                } else if (select.columnTypes().containsKey("BillingName")) {
                    assertTrue(titles.contains("Billing Name"));
                    assertTrue(titles.contains("Shipping Name"));
                    assertEquals("Name", def.table().fields().get("BillingName").titleKey());
                    assertEquals("Name", def.table().fields().get("ShippingName").titleKey());
                }
            }
        }
    }

    //  ● Sample lists
    /** Runs each list query in a private SQLite database. */
    private int checkLists(Path directory, boolean erp) throws Exception {
        var info = new DbConnectionInfo();
        info.setName("Lists" + UUID.randomUUID().toString().substring(0, 8));
        info.setDbServerType(DbServerType.Sqlite);
        info.setConnectionString("Database=" + directory.resolve("lists.db"));
        String previous = DbConfig.defaultConnectionName();
        Db.connections().add(info);
        try {
            DbConfig.setDefaultConnectionName(info.name());
            SystemSchema.register(info.name()).execute();
            if (erp) {
                Registry.registerSchemas(info.name()).execute();
            } else {
                minicrm.lib.Registry.registerSchemas(info.name()).execute();
            }
            var user = new AppUserAccounts(info).createFirstAdministrator("tester", "First User", UUID.randomUUID() + "Aa1!");
            if (erp) {
                SampleData.load(info, user.id());
                Registry.registerDescriptors();
            } else {
                minicrm.lib.SampleData.load(info);
                minicrm.lib.Registry.registerDescriptors();
            }
            DataRegistry.modules().forEach(module -> module.setConnectionName(info.name()));
            var context = new UserContext(user);
            int count = 0;
            for (var def : DataRegistry.modules()) {
                try (var module = def.create(context)) {
                    for (var select : def.selectList()) {
                        module.listSelect(select);
                        onFx(() -> {
                            new ListForm().checkHeaders(module, select);
                            return null;
                        });
                        count++;
                    }
                }
            }
            return count;
        } finally {
            DataRegistry.modules().clear();
            DataRegistry.locators().clear();
            DataRegistry.lookups().clear();
            DataRegistry.codeProviders().clear();
            DataRegistry.selectViews().clear();
            DataRegistry.configProperties().clear();
            DbConfig.setDefaultConnectionName(previous);
            Db.connections().remove(info.name());
            DbSchemas.remove(info.name());
        }
    }
    /** Checks the CRM lists, including system modules. */
    @Test
    void crmLists(@TempDir Path directory) throws Exception {
        assertEquals(9, checkLists(directory, false));
    }
    /** Checks sales, purchases, stock inquiries and the remaining ERP lists. */
    @Test
    void erpLists(@TempDir Path directory) throws Exception {
        assertEquals(72, checkLists(directory, true));
    }
}
