/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.lib;

import java.util.EnumSet;

import tripous.UserLevel;
import tripous.data.*;

/** Declares the CRM modules and their shared lookups, inputs and settings. */
public class RegistryVersion1 extends RegistryVersion {
    //  ● Shared fields
    /** Makes the customer an inherited key in a grid and a locator on a standalone form. */
    private void customerField(TableDef table, boolean detail) {
        if (detail) {
            table.addString("CustomerId", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.Hidden));
        } else {
            table.addString("CustomerId", 40, null, "Customer", EnumSet.of(FieldFlags.Required)).setLocator("Customer");
            var customer = table.addJoin("CustomerId", "Customer", "Customer", "Id");
            customer.addString("Code", 40);
            customer.addString("Name", 128);
        }
    }
    /** Declares both representations of a contact. */
    private void contactFields(TableDef table, boolean detail) {
        table.addId();
        customerField(table, detail);
        table.addString("FirstName", 64, null, null, EnumSet.of(FieldFlags.Required));
        table.addString("LastName", 64, null, null, EnumSet.of(FieldFlags.Required));
        table.addString("JobTitle", 96);
        table.addString("Email", 96);
        table.addString("Phone", 40);
        table.addBoolean("IsPrimaryContact", null, null, EnumSet.of(FieldFlags.Required));
        table.addTextBlob("Notes").setMemo();
    }
    /** Uses the same customer-scoped contact locator in both activity editors. */
    private void activityFields(TableDef table, boolean detail) {
        table.addId();
        customerField(table, detail);
        table.addString("ContactId", 40, null, detail ? null : "Contact", EnumSet.noneOf(FieldFlags.class)).setLocator("Contact");
        var contact = table.addJoin("ContactId", "Contact", "Contact", "Id");
        contact.addString("FirstName", 64);
        contact.addString("LastName", 64);
        table.addDateTime("ActivityDate", null, null, EnumSet.of(FieldFlags.Required))
                .setDateTimeDisplayMode(DateTimeDisplayMode.SeparateDateAndTime);
        table.addInteger("ActivityTypeId", null, "Activity Type", EnumSet.of(FieldFlags.Required)).setLookupSource("ActivityType");
        table.addString("Subject", 128, null, null, EnumSet.of(FieldFlags.Required));
        table.addString("Description", 4000, null, null, EnumSet.of(FieldFlags.Memo));
        table.addBoolean("IsClosed", null, null, EnumSet.of(FieldFlags.Required));
    }
    /** Adds substring filters on the projected list fields. */
    private void textFilters(SelectDef select, String... names) {
        for (String name : names) {
            select.addFilter(name, name, DataFieldType.String, BoolOp.And, ConditionOp.Contains);
        }
    }
    /** Treats the integer flag as a Boolean in the grid and search panel. */
    private void booleanFilter(SelectDef select, String name) {
        select.columnTypes().put(name, EnumSet.of(DataColumnType.Boolean));
        select.addFilter(name, name, DataFieldType.Boolean);
    }

    //  ● Modules
    /** Registers the editable activity type list. */
    private void registerActivityTypeModule() {
        var module = DataRegistry.addModule("ActivityType", "Activity Types", null,
                "select Id, Name, DisplayOrder from ActivityType order by DisplayOrder", true);
        var table = module.table();
        table.setName("ActivityType");
        table.addIntegerId();
        table.addString("Name", 64, null, null, EnumSet.of(FieldFlags.Required));
        table.addInteger("DisplayOrder", null, null, EnumSet.of(FieldFlags.Required));
    }
    /** Registers customers with both child collections. */
    private void registerCustomerModule() {
        var module = DataRegistry.addModule("Customer", "Customers", AppDataModule.class.getName(),
                "select Id, Code, Name, Email, Phone, City, IsActive, UpdatedAt from Customer order by Name", true);
        var box = new ItemFactBoxDef();
        box.setName("Structure");
        box.setTitleKey("Structure");
        box.setProviderClassName(DataModuleStructureFactBoxProvider.class.getName());
        module.factBoxes().add(box);
        module.setCodeProvider("CUSTOMER");
        var table = module.table();
        table.setName("Customer");
        table.addId();
        var audit = EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit, FieldFlags.ReadOnlyUI);
        table.addString("Code", 40, null, null, audit);
        table.addString("Name", 128, null, null, EnumSet.of(FieldFlags.Required));
        table.addString("Email", 96);
        table.addString("Phone", 40);
        table.addString("Website", 128);
        table.addString("City", 96);
        table.addBoolean("IsActive", null, null, EnumSet.of(FieldFlags.Required));
        table.addDateTime("CreatedAt", null, null, audit).setDisplayFormat("yyyy-MM-dd HH:mm");
        table.addDateTime("UpdatedAt", null, null, audit).setDisplayFormat("yyyy-MM-dd HH:mm");
        table.addTextBlob("Notes").setMemo();
        contactFields(table.addDetail("Contact", "Id", "CustomerId"), true);
        activityFields(table.addDetail("Activity", "Id", "CustomerId"), true);
        var select = module.selectList().getFirst();
        textFilters(select, "Code", "Name", "City");
        booleanFilter(select, "IsActive");
    }
    /** Projects joined names before applying user filters. */
    private void registerContactModule() {
        String sql = """
                select Id, CustomerId, Customer, FirstName, LastName, JobTitle, Email, Phone, IsPrimaryContact from (
                    select c.Id, c.CustomerId, u.Name as Customer, c.FirstName, c.LastName,
                           c.JobTitle, c.Email, c.Phone, c.IsPrimaryContact
                    from Contact c left join Customer u on u.Id = c.CustomerId
                ) ContactList order by Customer, LastName, FirstName
                """;
        var module = DataRegistry.addModule("Contact", "Contacts", AppDataModule.class.getName(), sql, true);
        module.table().setName("Contact");
        contactFields(module.table(), false);
        var select = module.selectList().getFirst();
        textFilters(select, "Customer", "LastName");
        booleanFilter(select, "IsPrimaryContact");
    }
    /** Uses the configured provider to concatenate contact names. */
    private void registerActivityModule() {
        String contact = Db.getDefaultConnectionInfo().getSqlProvider().concat("c.FirstName", "' '", "c.LastName");
        String sql = """
                select Id, CustomerId, Customer, ContactId, Contact, ActivityDate, ActivityType, Subject, IsClosed from (
                    select a.Id, a.CustomerId, u.Name as Customer, a.ContactId, %s as Contact,
                           a.ActivityDate, t.Name as ActivityType, a.Subject, a.IsClosed
                    from Activity a
                    left join Customer u on u.Id = a.CustomerId
                    left join Contact c on c.Id = a.ContactId
                    left join ActivityType t on t.Id = a.ActivityTypeId
                ) ActivityList order by ActivityDate desc, Subject
                """.formatted(contact);
        var module = DataRegistry.addModule("Activity", "Activities", AppDataModule.class.getName(), sql, true);
        module.table().setName("Activity");
        activityFields(module.table(), false);
        var select = module.selectList().getFirst();
        textFilters(select, "Customer", "Contact");
        select.addFilter("ActivityDate", "ActivityDate", DataFieldType.DateTime, BoolOp.And, ConditionOp.Between);
        textFilters(select, "ActivityType");
        select.columnTypes().put("ActivityDate", EnumSet.of(DataColumnType.DateTime));
        booleanFilter(select, "IsClosed");
    }

    //  ● Registration
    /** Registers the customer numbering series. */
    @Override
    public void registerCodeProviders() {
        DataRegistry.addOrUpdateCodeProvider("CUSTOMER");
    }
    /** Registers user and activity type choices. */
    @Override
    public void registerLookups() {
        DataRegistry.addLookup("SYS_APP_USER").setTableName("SYS_APP_USER").setValueField("Id").setDisplayField("UserName");
        DataRegistry.addLookup("ActivityType").setTableName("ActivityType").setForm("ActivityType")
                .setValueField("Id").setDisplayField("Name");
    }
    /** Restricts contact searches and key resolution to the activity customer. */
    @Override
    public void registerLocators() {
        var customer = DataRegistry.addLocator("Customer").setSource("Customer").setKeyField("Id").setForm("Customer");
        customer.addFields("Id", "Code", "Name");
        customer.addResultFields("Id", "Code", "Name");
        customer.addSearchFields("Code", "Name");
        var contact = DataRegistry.addLocator("Contact").setKeyField("Id").setForm("Contact");
        contact.setSource("select Id, CustomerId, FirstName, LastName from Contact where CustomerId = :CustomerId");
        contact.addParameter("CustomerId", DataFieldType.String, "CustomerId");
        contact.addFields("Id", "CustomerId", "FirstName", "LastName");
        contact.addResultFields("Id", "FirstName", "LastName");
        contact.addSearchFields("FirstName", "LastName");
    }
    /** Registers the shared system and CRM modules. */
    @Override
    public void registerModules() {
        SystemDefs.registerSysLogModule();
        SystemDefs.registerNumberSeriesModule();
        SystemDefs.registerAppUsersModule();
        SystemDefs.registerConfigModule();
        SystemDefs.registerLanguagesModule();
        registerActivityTypeModule();
        registerCustomerModule();
        registerContactModule();
        registerActivityModule();
    }
    /** Uses Call as the initial activity type. */
    @Override
    public void registerConfigProperties() {
        var property = DataRegistry.addConfigProperty(AppSettings.DefaultActivityType);
        property.setTitleKey("Default Activity Type");
        property.setGroupName("Mini CRM").setSecurityLevel(UserLevel.None).setKind(ConfigValueKind.Lookup)
                .setTypeName("ActivityType").setDefaultValue("1");
    }
    /** Returns the descriptor version. */
    @Override
    public int versionNumber() {
        return 1;
    }
}
