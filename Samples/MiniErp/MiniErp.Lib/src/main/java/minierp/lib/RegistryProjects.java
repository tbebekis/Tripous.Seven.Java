/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.util.EnumSet;

import tripous.data.*;

/** Registers version-one cost centers and projects. */
final class RegistryProjects {
    //  ● Person references
    /** Defines the shared person projection and its role-specific locator. */
    private static void addPerson(TableDef tblTop, String field, String alias, String locator) {
        var tblPerson = tblTop.addJoin(field, "Person", alias, "Id");
        tblTop.getField(field).setLocator(locator);
        tblPerson.addId("Id").setNullable(false);
        tblPerson.addString("Code", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit))
                .setNullable(false);
        tblPerson.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblPerson.addString("PostalCode", 16).setNullable(true).setGroup("Address");
    }

    //  ● Construction
    /** Prevents construction of this utility class. */
    private RegistryProjects() {
    }

    //  ● Registration
    /** Registers the CostCenter module. */
    static void registerCostCenter() {
        String sql = """
                select
                   CostCenter.Id,
                   CostCenter.Code,
                   CostCenter.Name,
                   CostCenter.ParentCostCenterId,
                   CostCenter.ManagerPersonId,
                   CostCenter.StartDate,
                   CostCenter.EndDate,
                   CostCenter.IsActive,
                   COALESCE(ManagerPerson.Code, '') as ManagerPerson__Code,
                   COALESCE(ManagerPerson.Name, '') as ManagerPerson__Name,
                   COALESCE(ManagerPerson.Title, '') as ManagerPerson__Title,
                   COALESCE(ParentCostCenter.Code, '') as ParentCostCenter__Code,
                   COALESCE(ParentCostCenter.Name, '') as ParentCostCenter__Name
                from
                  CostCenter
                    left join CostCenter ParentCostCenter on ParentCostCenter.Id = CostCenter.ParentCostCenterId
                    left join Person ManagerPerson on ManagerPerson.Id = CostCenter.ManagerPersonId
                """;
        var module = DataRegistry.addOrUpdateModule("CostCenter", null, null, sql);
        if (!module.table().fields().isEmpty()) {
            return;
        }
        var tblTop = module.table();
        tblTop.setName("CostCenter");
        tblTop.setKeyField("Id");
        tblTop.addId("Id").setNullable(false);
        tblTop.addString("Code", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit))
                .setNullable(false);
        tblTop.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addString("ParentCostCenterId", 40).setNullable(true).setLookupSource("CostCenter");
        tblTop.addString("ManagerPersonId", 40, null, "Manager").setNullable(true);
        tblTop.addDate("StartDate").setNullable(true);
        tblTop.addDate("EndDate").setNullable(true);
        tblTop.addBoolean("IsActive", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("true");
        tblTop.addTextBlob("Remarks").setNullable(true);
        addPerson(tblTop, "ManagerPersonId", "ManagerPerson", "Manager");
        var select = module.selectList().getFirst();
        select.addFilter("Name", "Name", DataFieldType.String);
        select.addFilter("Code", "Code", DataFieldType.String);
        select.addFilter("EndDate", "EndDate", DataFieldType.Date);
        select.addFilter("IsActive", "IsActive", DataFieldType.Boolean);
        select.addFilter("ManagerPerson__Code", "ManagerPerson__Code", DataFieldType.String);
        select.addFilter("ManagerPerson__Name", "ManagerPerson__Name", DataFieldType.String);
        select.addFilter("ManagerPerson__Title", "ManagerPerson__Title", DataFieldType.String);
        select.addFilter("StartDate", "StartDate", DataFieldType.Date);
        select.addFilter("ParentCostCenter__Code", "ParentCostCenter__Code", DataFieldType.String);
        select.addFilter("ParentCostCenter__Name", "ParentCostCenter__Name", DataFieldType.String);
        select.columnTypes().put("Id", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ParentCostCenterId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ParentCostCenter__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ParentCostCenter__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ManagerPersonId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("StartDate", EnumSet.of(DataColumnType.Date));
        select.columnTypes().put("EndDate", EnumSet.of(DataColumnType.Date));
        select.columnTypes().put("IsActive", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("ManagerPerson__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ManagerPerson__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ManagerPerson__Title", EnumSet.of(DataColumnType.Text));
    }
    /** Registers the Project module. */
    static void registerProject() {
        String sql = """
                select
                   Project.Id,
                   Project.Code,
                   Project.Name,
                   Project.CustomerId,
                   Project.ProjectStatusId,
                   case
                      when Project.ProjectStatusId = 0 then 'None'
                      when Project.ProjectStatusId = 1 then 'Draft'
                      when Project.ProjectStatusId = 2 then 'Active'
                      when Project.ProjectStatusId = 3 then 'Suspended'
                      when Project.ProjectStatusId = 4 then 'Completed'
                      when Project.ProjectStatusId = 5 then 'Cancelled'
                      else ''
                   end as ProjectStatus,
                   Project.StartDate,
                   Project.EndDate,
                   Project.CostCenterId,
                   Project.ManagerPersonId,
                   Project.IsActive,
                   COALESCE(Customer.Code, '') as Customer__Code,
                   COALESCE(Customer.Name, '') as Customer__Name,
                   COALESCE(Customer.Title, '') as Customer__Title,
                   COALESCE(CostCenter.Code, '') as CostCenter__Code,
                   COALESCE(CostCenter.Name, '') as CostCenter__Name,
                   COALESCE(ManagerPerson.Code, '') as ManagerPerson__Code,
                   COALESCE(ManagerPerson.Name, '') as ManagerPerson__Name,
                   COALESCE(ManagerPerson.Title, '') as ManagerPerson__Title
                from
                  Project
                    left join Person Customer on Customer.Id = Project.CustomerId
                    left join CostCenter CostCenter on CostCenter.Id = Project.CostCenterId
                    left join Person ManagerPerson on ManagerPerson.Id = Project.ManagerPersonId
                """;
        var module = DataRegistry.addOrUpdateModule("Project", null, null, sql);
        if (!module.table().fields().isEmpty()) {
            return;
        }
        module.setCodeProvider("Project");
        var tblTop = module.table();
        tblTop.setName("Project");
        tblTop.setKeyField("Id");
        tblTop.addId("Id").setNullable(false);
        tblTop.addString("Code", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit, FieldFlags.ReadOnlyUI))
                .setNullable(false);
        tblTop.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addString("CustomerId", 40, null, "Customer").setNullable(true);
        tblTop.addInteger("ProjectStatusId", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("0").setLookupSource(ProjectStatus.class.getSimpleName());
        tblTop.addDate("StartDate").setNullable(true);
        tblTop.addDate("EndDate").setNullable(true);
        tblTop.addString("CostCenterId", 40).setNullable(true).setLookupSource("CostCenter");
        tblTop.addString("ManagerPersonId", 40, null, "Manager").setNullable(true);
        tblTop.addBoolean("IsActive", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("true");
        tblTop.addTextBlob("Remarks").setNullable(true);
        addPerson(tblTop, "CustomerId", "Customer", "Customer");
        addPerson(tblTop, "ManagerPersonId", "ManagerPerson", "Manager");
        var select = module.selectList().getFirst();
        select.addFilter("Name", "Name", DataFieldType.String);
        select.addFilter("Code", "Code", DataFieldType.String);
        select.addFilter("CostCenter__Code", "CostCenter__Code", DataFieldType.String);
        select.addFilter("CostCenter__Name", "CostCenter__Name", DataFieldType.String);
        select.addFilter("Customer__Code", "Customer__Code", DataFieldType.String);
        select.addFilter("Customer__Name", "Customer__Name", DataFieldType.String);
        select.addFilter("Customer__Title", "Customer__Title", DataFieldType.String);
        select.addFilter("EndDate", "EndDate", DataFieldType.Date);
        select.addFilter("IsActive", "IsActive", DataFieldType.Boolean);
        select.addFilter("ManagerPerson__Code", "ManagerPerson__Code", DataFieldType.String);
        select.addFilter("ManagerPerson__Name", "ManagerPerson__Name", DataFieldType.String);
        select.addFilter("ManagerPerson__Title", "ManagerPerson__Title", DataFieldType.String);
        select.addFilter("ProjectStatus", "ProjectStatus", DataFieldType.String);
        select.addFilter("StartDate", "StartDate", DataFieldType.Date);
        select.columnTypes().put("Id", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CustomerId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ProjectStatusId", EnumSet.of(DataColumnType.Integer));
        select.columnTypes().put("ProjectStatus", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("StartDate", EnumSet.of(DataColumnType.Date));
        select.columnTypes().put("EndDate", EnumSet.of(DataColumnType.Date));
        select.columnTypes().put("CostCenterId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ManagerPersonId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("IsActive", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("Customer__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Customer__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Customer__Title", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CostCenter__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CostCenter__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ManagerPerson__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ManagerPerson__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ManagerPerson__Title", EnumSet.of(DataColumnType.Text));
    }
}
