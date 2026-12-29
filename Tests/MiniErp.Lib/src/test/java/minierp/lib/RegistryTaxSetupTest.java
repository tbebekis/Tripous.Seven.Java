/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.List;

import minierp.common.TaxResolveArgs;
import minierp.common.TradeType;
import org.junit.jupiter.api.Test;
import tripous.Sys;
import tripous.data.*;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises tax setup through public data modules and the transaction-independent resolver. */
class RegistryTaxSetupTest extends RegistryVersion1Fixture {
    //  ● List queries
    /** Checks the projection, lookup references and a typed equality filter on a populated list. */
    private void checkList(String name, int rows, int filterCount, String field, Object value) throws SQLException {
        var def = DataRegistry.modules().get(name);
        def.checkDescriptor();
        for (var item : def.table().fields()) {
            if (item.lookupSource() != null && !item.lookupSource().isBlank()) {
                assertNotNull(DataRegistry.lookups().find(item.lookupSource()), item.name());
            }
        }
        try (var module = def.create(context)) {
            var select = def.selectList().getFirst();
            assertEquals(rows, module.listSelect(select), name);
            var tblList = module.listTable();
            assertEquals(select.columnTypes().size(), tblList.columns().size(), name);
            for (var column : select.columnTypes().keySet()) {
                assertNotNull(tblList.findColumn(column), column);
            }
            var filters = module.getListFilterDefinitions(select);
            assertEquals(filterCount, filters.size(), name);
            for (var filter : filters) {
                assertNotNull(tblList.findColumn(filter.fieldName()), filter.fieldName());
            }
            var selected = new SqlFilterDefs();
            selected.add(filters.get(field).setValue(value));
            assertTrue(module.listSelect(select, selected) > 0, name);
            for (var row : module.listTable().rows()) {
                assertEquals(value, row.get(field), name);
            }
        }
    }
    /** Verifies all seven definitions in their relative registration order. */
    @Test
    void lists() throws SQLException {
        var names = List.of("TaxClause", "TaxRate", "TaxRule", "TaxProductGroup", "TaxOffice",
                "TaxBusinessGroup", "TaxJurisdiction");
        assertEquals(names, DataRegistry.modules().stream().map(ModuleDef::name).filter(names::contains).toList());
        checkList("TaxClause", 3, 4, "Code", "EXPORT");
        checkList("TaxRate", 6, 5, "TaxPercent", new BigDecimal("24"));
        checkList("TaxRule", 14, 22, "DestinationTaxJurisdiction__Code", "GR");
        checkList("TaxProductGroup", 4, 3, "Code", "STANDARD");
        checkList("TaxOffice", 5, 2, "Code", "TAX-001");
        checkList("TaxBusinessGroup", 4, 3, "Code", "REGISTERED");
        checkList("TaxJurisdiction", 5, 10, "TaxJurisdictionType", "TaxZone");
    }

    //  ● Tax calculation
    /** Builds a sales request using the business and product groups of the sample order. */
    private TaxResolveArgs sale() throws SQLException {
        var store = store();
        var args = new TaxResolveArgs();
        args.setTaxableAmount(new BigDecimal("100"));
        args.setTradeType(TradeType.Sales);
        args.setTaxBusinessGroupId(store.stringResult("select Id from TaxBusinessGroup where Code='REGISTERED'"));
        args.setTaxProductGroupId(store.stringResult("select Id from TaxProductGroup where Code='STANDARD'"));
        args.setOriginTaxJurisdictionId(store.stringResult("select Id from TaxJurisdiction where Code='GR'"));
        args.destinationAddress().setCountryId(store.stringResult("select Id from Country where Code='GR'"));
        return args;
    }
    /** Replaces a rule's rate and clause and checks both its joined list and the resolved snapshot. */
    @Test
    void clausesRatesAndRules() throws SQLException {
        try (var clauses = DataRegistry.createModule("TaxClause", context);
             var rates = DataRegistry.createModule("TaxRate", context);
             var rules = DataRegistry.createModule("TaxRule", context)) {
            clauses.insert();
            clauses.currentRow().set("Code", "DEMO-TAX");
            clauses.currentRow().set("Name", "Sample Tax Clause");
            clauses.currentRow().set("ClauseText", "Applies to the test rule.");
            var clauseId = clauses.commit(true);
            rates.insert();
            rates.currentRow().set("Code", "DEMO-RATE");
            rates.currentRow().set("Name", "Sample Tax Rate");
            var percent = new BigDecimal("16.2575");
            rates.currentRow().set("TaxPercent", percent);
            var rateId = rates.commit(true);
            assertTrue(rates.edit(rateId));
            assertEquals(percent, rates.currentRow().get("TaxPercent"));
            assertEquals(1, ((Number) rates.currentRow().get("TaxTypeId")).intValue());
            assertTrue(Sys.toBoolean(rates.currentRow().get("IsActive")));

            var id = store().stringResult("select Id from TaxRule where Code='GR-REGISTERED-STANDARD'");
            assertTrue(rules.edit(id));
            rules.currentRow().set("TaxClauseId", clauseId);
            rules.currentRow().set("TaxRateId", rateId);
            rules.commit(true);
            var select = rules.moduleDef().selectList().getFirst();
            assertTrue(rules.listSelect(select) > 0);
            var row = rules.listTable().findRow("Id", id);
            assertEquals("DEMO-TAX", row.get("TaxClause__Code"));
            assertEquals("DEMO-RATE", row.get("TaxRate__Code"));
            assertEquals("Percentage", row.get("TaxCalculationType"));
            assertEquals("None", row.get("TradeType"));
            assertEquals(0, rules.listSelect("select * from (" + select.sqlText() + ") Rules where 1 = 0"));

            var result = new TaxResolver(store()).resolve(sale());
            assertEquals(1, result.components().size());
            var component = result.components().getFirst();
            assertEquals(id, component.taxRuleId());
            assertEquals(rateId, component.taxRateId());
            assertEquals(clauseId, component.taxClauseId());
            assertEquals("Applies to the test rule.", component.taxClauseText());
            assertEquals(percent, component.taxRatePercent());
            assertEquals(percent, result.taxAmount());
        }
    }
    /** Resolves a newly added district through its postal prefix and its parent country's rule. */
    @Test
    void jurisdictionHierarchy() throws SQLException {
        var args = sale();
        var resolver = new TaxResolver(store());
        try (var module = DataRegistry.createModule("TaxJurisdiction", context)) {
            module.insert();
            var row = module.currentRow();
            row.set("Code", "GR-ATH");
            row.set("Name", "Athens district");
            row.set("ParentId", args.originTaxJurisdictionId());
            row.set("CountryId", args.destinationAddress().countryId());
            row.set("JurisdictionTypeId", TaxJurisdictionType.City.value());
            row.set("PostalCodePattern", "105*");
            var id = module.commit(true);
            args.destinationAddress().setPostalCode("10563");
            var result = resolver.resolve(args);
            assertEquals(id, result.destinationTaxJurisdictionId());
            assertEquals(new BigDecimal("24.0000"), result.taxAmount());
            assertTrue(module.edit(id));
            module.currentRow().set("IsActive", 0);
            module.commit(true);
            assertEquals(args.originTaxJurisdictionId(), resolver.resolve(args).destinationTaxJurisdictionId());
        }
    }
}
