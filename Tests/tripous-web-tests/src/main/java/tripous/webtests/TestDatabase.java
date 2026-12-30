/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.webtests;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.DependsOn;
import org.springframework.stereotype.Component;
import tripous.UserLevel;
import tripous.data.DataRegistry;
import tripous.data.Db;
import tripous.data.DbConnectionInfo;
import tripous.data.DbSchemas;
import tripous.data.ItemInfoFactBoxProvider;
import tripous.data.ModuleDef;
import tripous.data.SqlStore;
import tripous.webdesk.WebDeskRegistry;
import tripous.webdesk.WebFormDef;

/** Disposable data for authenticated browser tests, isolated from application databases. */
@Component
@ConditionalOnProperty(name = "tripous.test.data", havingValue = "true")
@DependsOn("workspaceDefinitions")
final class TestDatabase implements AutoCloseable {
    private final Path file;
    private final DbConnectionInfo connection = new DbConnectionInfo();
    private final ModuleDef module = new ModuleDef();
    private final List<WebFormDef> forms = new ArrayList<>();

    //  ● Definitions
    /** Registers a versioned customer module with an item summary. */
    private void prepare() throws SQLException {
        connection.setName(file.getFileName().toString());
        connection.setConnectionString("Database=" + file);
        Db.connections().add(connection);
        var store = new SqlStore(connection);
        store.execSql("create table Customer (Id text primary key, Caption text unique, Stamp text not null)");
        module.setName("Customer");
        module.setConnectionName(connection.name());
        module.setSecurityLevel(UserLevel.User).setRowVersionFieldName("Stamp").setRequireRowVersionOnDelete(true);
        module.table().setName("Customer");
        module.table().addStringId();
        module.table().addString("Caption", 40).setDefaultValue("New customer");
        module.table().addString("Stamp", 36);
        module.factBoxes().findOrAdd("Info").setProviderClassName(ItemInfoFactBoxProvider.class.getName());
        module.selectList().add("ByName", "select Id, Caption from Customer order by Caption");
        DataRegistry.modules().add(module);
    }
    /** Declares a test form without changing the existing navigation commands. */
    private WebFormDef form(String name) {
        var form = WebDeskRegistry.addForm(name).setModule(module.name()).setViewName("partials/webForm");
        forms.add(form);
        form.checkDescriptor();
        return form;
    }

    //  ● Construction
    /** Creates a fresh database and two forms with different write policies. */
    TestDatabase() throws IOException, SQLException {
        file = Files.createTempFile("tripous-web-", ".db");
        try {
            prepare();
            form("CustomerView").setReadOnly(true);
            form("CustomerEdit");
        } catch (SQLException | RuntimeException error) {
            close();
            throw error;
        }
    }

    //  ● Cleanup
    /** Releases the temporary database and definitions when the host shuts down. */
    @Override
    public void close() throws IOException {
        forms.forEach(WebDeskRegistry.forms()::remove);
        DataRegistry.modules().remove(module);
        Db.connections().remove(connection.name());
        DbSchemas.remove(connection.name());
        Files.deleteIfExists(file);
    }
}
