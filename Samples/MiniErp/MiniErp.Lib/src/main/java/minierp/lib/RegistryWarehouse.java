/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.util.EnumSet;
import java.util.List;

import tripous.data.*;

/** Defines the version-one Warehouse module and its detail tables. */
final class RegistryWarehouse {
    //  ● List query
    /** Defines filters and column types for the projected fields. */
    private static void configureList(SelectDef select) {
        select.addFilter("Name", "Name", DataFieldType.String);
        select.addFilter("AddressLine1", "AddressLine1", DataFieldType.String);
        select.addFilter("AddressLine2", "AddressLine2", DataFieldType.String);
        select.addFilter("AffectsAvailability", "AffectsAvailability", DataFieldType.Boolean);
        select.addFilter("AllowNegativeStock", "AllowNegativeStock", DataFieldType.Boolean);
        select.addFilter("Branch__Code", "Branch__Code", DataFieldType.String);
        select.addFilter("Branch__Name", "Branch__Name", DataFieldType.String);
        select.addFilter("City", "City", DataFieldType.String);
        select.addFilter("Code", "Code", DataFieldType.String);
        select.addFilter("Company__Code", "Company__Code", DataFieldType.String);
        select.addFilter("Company__Name", "Company__Name", DataFieldType.String);
        select.addFilter("Company__Title", "Company__Title", DataFieldType.String);
        select.addFilter("Country__Code", "Country__Code", DataFieldType.String);
        select.addFilter("Country__Name", "Country__Name", DataFieldType.String);
        select.addFilter("Email", "Email", DataFieldType.String);
        select.addFilter("IsActive", "IsActive", DataFieldType.Boolean);
        select.addFilter("IsVirtual", "IsVirtual", DataFieldType.Boolean);
        select.addFilter("Phone", "Phone", DataFieldType.String);
        select.addFilter("PostalCode", "PostalCode", DataFieldType.String);
        select.addFilter("ResponsiblePerson__Code", "ResponsiblePerson__Code", DataFieldType.String);
        select.addFilter("ResponsiblePerson__Name", "ResponsiblePerson__Name", DataFieldType.String);
        select.addFilter("ResponsiblePerson__Title", "ResponsiblePerson__Title", DataFieldType.String);
        select.addFilter("WarehouseType", "WarehouseType", DataFieldType.String);
        select.columnTypes().put("Id", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CompanyId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("BranchId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("WarehouseTypeId", EnumSet.of(DataColumnType.Integer));
        select.columnTypes().put("WarehouseType", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("AddressLine1", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("AddressLine2", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("City", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("PostalCode", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CountryId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Phone", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Email", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ResponsiblePersonId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("IsActive", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("IsVirtual", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("AllowNegativeStock", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("AffectsAvailability", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("Company__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Company__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Company__Title", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Branch__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Branch__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Country__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Country__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ResponsiblePerson__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ResponsiblePerson__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ResponsiblePerson__Title", EnumSet.of(DataColumnType.Text));
    }

    //  ● Detail tables
    /** Defines the WarehouseLocation detail. */
    private static void addWarehouseLocation(TableDef tblTop) {
        var tblWarehouseLocation = tblTop.addDetail("WarehouseLocation", "Id", "WarehouseId");
        tblWarehouseLocation.setKeyField("Id");
        tblWarehouseLocation.addId("Id").setNullable(false);
        tblWarehouseLocation.addString("WarehouseId", 40, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false);
        tblWarehouseLocation.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false);
        tblWarehouseLocation.addString("Zone", 40).setNullable(true);
        tblWarehouseLocation.addString("Aisle", 40).setNullable(true);
        tblWarehouseLocation.addString("Rack", 40).setNullable(true);
        tblWarehouseLocation.addString("Shelf", 40).setNullable(true);
        tblWarehouseLocation.addString("Bin", 40).setNullable(true);
        tblWarehouseLocation.addBoolean("IsActive", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("true");
        tblWarehouseLocation.addTextBlob("Notes").setNullable(true).setLargeMemo();
    }

    //  ● Construction
    /** Prevents construction of this utility class. */
    private RegistryWarehouse() {
    }

    //  ● Registration
    /** Registers the Warehouse module and its list query. */
    static void registerWarehouse() {
        String sql = """
                select
                   Warehouse.Id,
                   Warehouse.Code,
                   Warehouse.Name,
                   Warehouse.CompanyId,
                   Warehouse.BranchId,
                   Warehouse.WarehouseTypeId,
                   case
                      when Warehouse.WarehouseTypeId = 0 then 'None'
                      when Warehouse.WarehouseTypeId = 1 then 'Main'
                      when Warehouse.WarehouseTypeId = 2 then 'Store'
                      when Warehouse.WarehouseTypeId = 3 then 'Transit'
                      when Warehouse.WarehouseTypeId = 4 then 'Production'
                      when Warehouse.WarehouseTypeId = 5 then 'Scrap'
                      when Warehouse.WarehouseTypeId = 6 then 'Virtual'
                      else ''
                   end as WarehouseType,
                   Warehouse.AddressLine1,
                   Warehouse.AddressLine2,
                   Warehouse.City,
                   Warehouse.PostalCode,
                   Warehouse.CountryId,
                   Warehouse.Phone,
                   Warehouse.Email,
                   Warehouse.ResponsiblePersonId,
                   Warehouse.IsActive,
                   Warehouse.IsVirtual,
                   Warehouse.AllowNegativeStock,
                   Warehouse.AffectsAvailability,
                   COALESCE(Company.Code, '') as Company__Code,
                   COALESCE(Company.Name, '') as Company__Name,
                   COALESCE(Company.Title, '') as Company__Title,
                   COALESCE(Branch.Code, '') as Branch__Code,
                   COALESCE(Branch.Name, '') as Branch__Name,
                   COALESCE(Country.Code, '') as Country__Code,
                   COALESCE(Country.Name, '') as Country__Name,
                   COALESCE(ResponsiblePerson.Code, '') as ResponsiblePerson__Code,
                   COALESCE(ResponsiblePerson.Name, '') as ResponsiblePerson__Name,
                   COALESCE(ResponsiblePerson.Title, '') as ResponsiblePerson__Title
                from
                  Warehouse
                    left join Company Company on Company.Id = Warehouse.CompanyId
                    left join CompanyBranch Branch on Branch.Id = Warehouse.BranchId
                    left join Country Country on Country.Id = Warehouse.CountryId
                    left join Person ResponsiblePerson on ResponsiblePerson.Id = Warehouse.ResponsiblePersonId
                """;
        var module = DataRegistry.addOrUpdateModule("Warehouse", null, null, sql);
        if (!module.table().fields().isEmpty()) {
            return;
        }
        module.setCodeProvider("Warehouse");
        var tblTop = module.table();
        tblTop.setName("Warehouse");
        tblTop.setKeyField("Id");
        tblTop.fieldGroups().addAll(List.of("Address", "Settings", "Appearance", "Notes"));
        tblTop.addId("Id").setNullable(false);
        tblTop.addString("Code", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit, FieldFlags.ReadOnlyUI))
                .setNullable(false);
        tblTop.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addString("CompanyId", 40, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue(SystemSchema.DEFAULT_COMPANY_ID).setLookupSource("Company");
        tblTop.addString("BranchId", 40).setNullable(true).setLookupSource("CompanyBranch");
        tblTop.addInteger("WarehouseTypeId", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("0").setLookupSource(WarehouseType.class.getSimpleName());
        tblTop.addString("AddressLine1", 160).setNullable(true).setGroup("Address");
        tblTop.addString("AddressLine2", 160).setNullable(true).setGroup("Address");
        tblTop.addString("City", 96).setNullable(true).setGroup("Address");
        tblTop.addString("PostalCode", 16).setNullable(true).setGroup("Address");
        tblTop.addString("CountryId", 40).setNullable(true).setGroup("Address").setLookupSource("Country");
        tblTop.addString("Phone", 32).setNullable(true).setGroup("Address");
        tblTop.addString("Email", 96).setNullable(true).setGroup("Address");
        tblTop.addString("ResponsiblePersonId", 40, null, "Responsible Person").setNullable(true).setGroup("Settings");
        tblTop.addBoolean("IsActive", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("true").setGroup("Settings");
        tblTop.addBoolean("IsVirtual", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("false").setGroup("Settings");
        tblTop.addBoolean("AllowNegativeStock", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("false").setGroup("Settings");
        tblTop.addBoolean("AffectsAvailability", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("true").setGroup("Settings");
        tblTop.addTextBlob("Remarks").setNullable(true).setLargeMemo().setGroup("Notes");
        var tblResponsiblePerson = tblTop.addJoin("ResponsiblePersonId", "Person", "ResponsiblePerson", "Id");
        tblTop.getField("ResponsiblePersonId").setLocator("Employee");
        tblResponsiblePerson.addId("Id").setNullable(false);
        tblResponsiblePerson.addString("Code", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit))
                .setNullable(false);
        tblResponsiblePerson.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false);
        tblResponsiblePerson.addString("PostalCode", 16).setNullable(true).setGroup("Address");
        configureList(module.selectList().getFirst());
        addWarehouseLocation(tblTop);
    }
}
