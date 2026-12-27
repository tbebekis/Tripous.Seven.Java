/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package passwordmanager.data;

import java.util.EnumSet;

import tripous.UserLevel;
import tripous.data.BoolOp;
import tripous.data.ConditionOp;
import tripous.data.ConfigScope;
import tripous.data.ConfigValueKind;
import tripous.data.DataFieldType;
import tripous.data.DataRegistry;
import tripous.data.FieldFlags;
import tripous.data.SystemDefs;
import tripous.desktop.fx.DesktopRegistry;

/** Describes the two generated forms and application settings. */
public class RegistryVersion1 extends RegistryVersion {
    //  ● Modules
    /** Registers the editable category lookup. */
    private void registerCategoryModule() {
        String sql = "select Id, Name, DisplayOrder from Category order by DisplayOrder";
        var module = DataRegistry.addModule("Category", "Categories", null, sql, true);
        module.selectList().getFirst().addFilter("Name", "Name", DataFieldType.String, BoolOp.And, ConditionOp.Contains);
        var table = module.table();
        table.setName("Category");
        table.addIntegerId();
        table.addString("Name", 64, null, null, EnumSet.of(FieldFlags.Required));
        table.addInteger("DisplayOrder", null, null, EnumSet.of(FieldFlags.Required));
    }
    /** Keeps passwords and notes out of the list query. */
    private void registerCredentialModule() {
        String sql = """
                select c.Id, c.Title, c.UserName, c.Url, cat.Name as Category, c.CreatedAt, c.UpdatedAt
                from Credential c left join Category cat on cat.Id = c.CategoryId
                order by c.Title
                """;
        var module = DataRegistry.addModule("Credential", "Credentials", CredentialDataModule.class.getName(), sql, true);
        var table = module.table();
        table.setName("Credential");
        table.addId();
        table.addInteger("CategoryId", null, "Category", EnumSet.of(FieldFlags.Required)).setLookupSource("Category");
        table.addString("Title", 128, null, null, EnumSet.of(FieldFlags.Required));
        table.addString("UserName", 128);
        table.addString("Url", 512);
        table.addTextBlob("Password").setMemo();
        table.addTextBlob("Notes").setMemo();
        var audit = EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI, FieldFlags.ReadOnlyEdit);
        table.addDateTime("CreatedAt", null, null, audit);
        table.addDateTime("UpdatedAt", null, null, audit);
        var select = module.selectList().getFirst();
        for (String field : new String[]{"Title", "UserName", "Url"}) {
            select.addFilter(field, "c." + field, DataFieldType.String, BoolOp.And, ConditionOp.Contains);
        }
        select.addFilter("Category", "cat.Name", DataFieldType.String, BoolOp.And, ConditionOp.Contains);
        select.addFilter("UpdatedAt", "c.UpdatedAt", DataFieldType.DateTime, BoolOp.And, ConditionOp.Between);
    }
    /** Defines a system-wide vault setting. */
    private void setting(String name, String title, String group, ConfigValueKind kind, String value) {
        var property = DataRegistry.addConfigProperty("PasswordManager." + name);
        property.setTitleKey(title);
        property.setGroupName(group).setSecurityLevel(UserLevel.None).setKind(kind).setDefaultValue(value)
                .setScopes(EnumSet.of(ConfigScope.System));
    }

    //  ● Registration
    /** Resolves category keys to names. */
    @Override
    public void registerLookupSources() {
        DataRegistry.addLookup("Category").setTableName("Category").setForm("Category")
                .setValueField("Id").setDisplayField("Name");
    }
    /** Registers the system services and application modules. */
    @Override
    public void registerModules() {
        SystemDefs.registerSysLogModule();
        SystemDefs.registerConfigModule();
        registerCategoryModule();
        registerCredentialModule();
    }
    /** Publishes both forms in the Vault group. */
    @Override
    public void registerForms() {
        DesktopRegistry.addForm("Category", "Category", null, "Categories", "Vault");
        DesktopRegistry.addForm("Credential", "Credential", null, "Credentials", "Vault");
    }
    /** Registers master password policy and startup preferences. */
    @Override
    public void registerConfigProperties() {
        setting("KdfIterations", "KDF Iterations", "Vault Security", ConfigValueKind.Integer, "100000");
        setting("MinimumPasswordLength", "Minimum Master Password Length", "Vault Security", ConfigValueKind.Integer, "8");
        setting("AutoOpenCredentialList", "Auto Open Credential List", "Password Manager", ConfigValueKind.Boolean, "true");
    }
    /** Returns the descriptor version. */
    @Override
    public int versionNumber() {
        return 1;
    }
}
