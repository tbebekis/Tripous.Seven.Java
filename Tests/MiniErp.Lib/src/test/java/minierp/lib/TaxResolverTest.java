/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import minierp.common.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.TypeStore;
import tripous.data.*;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises tax resolution against a private SQLite installation without sample data. */
class TaxResolverTest {
    private SqlStore store;
    private ITaxResolver resolver;
    private TaxResolveArgs args;

    //  ● Fixture
    /** Installs the real schema with two countries in a zone and one local district. */
    @BeforeEach
    void prepare(@TempDir Path directory) throws SQLException {
        var info = new DbConnectionInfo();
        info.setName("Tax" + UUID.randomUUID().toString().substring(0, 8));
        info.setDbServerType(DbServerType.Sqlite);
        info.setConnectionString("Database=" + directory.resolve("tax.db"));
        SchemaTest.install(info, false);
        store = new SqlStore(info);
        store.execSql("insert into TaxBusinessGroup (Id, Code, Name) values ('b','B','Business')");
        store.execSql("insert into TaxProductGroup (Id, Code, Name) values ('p','P','Product')");
        store.execSql("insert into TaxClause (Id, Code, Name, ClauseText) values ('c','C','Clause','Reverse charge')");
        store.execSql("insert into TaxRate (Id, Code, Name, TaxPercent) values ('r','R','Rate',12.5)");
        store.execSql("insert into Country (Id, Code, Iso2, Name) values ('gr','GR','GR','Greece'),('it','IT','IT','Italy')");
        store.execSql("""
                insert into TaxJurisdiction (Id, Code, Name, ParentId, CountryId, JurisdictionTypeId, RegionCode, PostalCodePattern)
                values ('zone','Z','Zone',null,null,6,null,null),
                       ('g','G','Greece','zone','gr',1,null,null),
                       ('i','I','Italy','zone','it',1,null,null),
                       ('local','L','Local','g','gr',4,'Attica','10*')
                """);
        resolver = new TaxResolver(store);
        args = new TaxResolveArgs();
        args.setTaxableAmount(new BigDecimal("100"));
        args.setTaxBusinessGroupId("b");
        args.setTaxProductGroupId("p");
        args.setTradeType(TradeType.Sales);
        args.setTradeDate(LocalDateTime.of(2026, 12, 28, 17, 30));
        args.setDestinationTaxJurisdictionId("G");
    }
    /** Adds a percentage rule with optional geographic restrictions. */
    private void rule(String id, String from, String to) throws SQLException {
        store.execSql("""
                insert into TaxRule (Id, Code, Name, TaxBusinessGroupId, TaxProductGroupId, TaxRateId,
                                     OriginTaxJurisdictionId, DestinationTaxJurisdictionId)
                values (:Id, :Id, :Id, 'b', 'p', 'r', :Origin, :Destination)
                """, new SqlParams().add("Id", id).add("Origin", from).add("Destination", to));
    }

    //  ● Jurisdictions
    /** Preserves all seven stored codes and registry discovery. */
    @Test
    void jurisdictionCodes() {
        assertSame(TaxJurisdictionType.class, TypeStore.find(TaxJurisdictionType.class.getName()));
        assertEquals(7, TaxJurisdictionType.values().length);
        for (var item : TaxJurisdictionType.values()) {
            assertEquals(item.ordinal(), item.value());
            assertSame(item, TaxJurisdictionType.fromValue(item.value()));
        }
        assertThrows(IllegalArgumentException.class, () -> TaxJurisdictionType.fromValue(7));
    }
    /** Falls back to address criteria, follows parents and prefers destination before origin. */
    @Test
    void addressAndRulePrecedence() throws SQLException {
        rule("generic", null, null);
        rule("origin", "i", null);
        rule("country", null, "g");
        rule("both", "i", "g");
        args.setOriginTaxJurisdictionId("I");
        args.setDestinationTaxJurisdictionId("missing");
        args.destinationAddress().setCountryId("GR");
        args.destinationAddress().setRegion("ATTICA");
        args.destinationAddress().setPostalCode("10500");
        var result = resolver.resolve(args);
        assertEquals("local", result.destinationTaxJurisdictionId());
        assertEquals(List.of("both"), result.components().stream().map(TaxComponent::taxRuleId).toList());
        assertEquals("g", result.components().getFirst().taxJurisdictionId());
        store.execSql("update TaxRule set IsActive=0 where Id='both'");
        assertEquals("country", resolver.resolve(args).components().getFirst().taxRuleId());
        args.destinationAddress().setPostalCode("20500");
        assertEquals("g", resolver.resolve(args).destinationTaxJurisdictionId());
        args.setDestinationTaxJurisdictionId("i");
        assertEquals("i", resolver.resolve(args).destinationTaxJurisdictionId());
        store.execSql("update TaxJurisdiction set ParentId='local' where Id='g'");
        args.setDestinationTaxJurisdictionId("local");
        assertEquals("country", resolver.resolve(args).components().getFirst().taxRuleId());
    }
    /** Requires distinct jurisdictions sharing the destination zone. */
    @Test
    void zoneAndReverseCharge() throws SQLException {
        rule("zoneRule", null, "zone");
        store.execSql("update TaxRule set IsReverseCharge=-1, TaxClauseId='c'");
        assertTrue(resolver.resolve(args).components().isEmpty());
        args.setOriginTaxJurisdictionId("g");
        assertTrue(resolver.resolve(args).components().isEmpty());
        args.setOriginTaxJurisdictionId("i");
        var result = resolver.resolve(args);
        assertTrue(result.isReverseCharge());
        assertFalse(result.isExempt());
        assertEquals(0, result.taxAmount().signum());
        assertEquals("Reverse charge", result.components().getFirst().taxClauseText());
        store.execSql("update TaxJurisdiction set ParentId=null where Id='i'");
        assertTrue(resolver.resolve(args).components().isEmpty());
    }

    //  ● Calculations
    /** Uses priority then ID and accumulates rounded tax before applying tax on tax. */
    @Test
    void compoundTax() throws SQLException {
        rule("b", null, null);
        rule("a", null, null);
        rule("z", null, null);
        store.execSql("update TaxRule set Priority=-1 where Id='z'");
        store.execSql("update TaxRule set TaxCalculationTypeId=2 where Id='b'");
        var result = resolver.resolve(args);
        assertEquals(List.of("z", "a", "b"), result.components().stream().map(TaxComponent::taxRuleId).toList());
        var last = result.components().getLast();
        assertEquals(3, last.sequenceNo());
        assertEquals("g", last.taxJurisdictionId());
        assertEquals(new BigDecimal("125.0000"), last.taxableAmount());
        assertEquals(new BigDecimal("40.6250"), result.taxAmount());
        assertEquals(new BigDecimal("40.6250"), result.taxPercent());
        store.execSql("update TaxRule set IsExempt=2 where Id='z'");
        assertFalse(resolver.resolve(args).isExempt());
        store.execSql("update TaxRule set IsExempt=2");
        assertTrue(resolver.resolve(args).isExempt());
        assertEquals(0, resolver.resolve(args).taxAmount().signum());
    }
    /** Rounds both signs away from zero at a midpoint and derives the effective rate. */
    @Test
    void roundingAndEmptyInputs() throws SQLException {
        rule("generic", null, null);
        args.setTaxableAmount(new BigDecimal("0.0004"));
        assertEquals(new BigDecimal("0.0001"), resolver.resolve(args).taxAmount());
        args.setTaxableAmount(new BigDecimal("-0.0004"));
        assertEquals(new BigDecimal("-0.0001"), resolver.resolve(args).taxAmount());
        assertEquals(new BigDecimal("25.0000"), resolver.resolve(args).taxPercent());
        args.setDestinationTaxJurisdictionId("");
        assertTrue(resolver.resolve(args).components().isEmpty());
        args.setOriginTaxJurisdictionId("g");
        args.setTaxableAmount(BigDecimal.ZERO);
        assertTrue(resolver.resolve(args).components().isEmpty());
        args.setTaxableAmount(BigDecimal.TEN);
        args.setTaxProductGroupId("\u00a0");
        assertTrue(resolver.resolve(args).components().isEmpty());
        assertThrows(NullPointerException.class, () -> resolver.resolve(null));
    }
    /** Checks inclusive dates, trade type, active rates and transaction ownership. */
    @Test
    void transactionAndEligibility() throws SQLException {
        rule("sale", null, null);
        store.execSql("update TaxRule set ValidFrom='2026-12-28', ValidTo='2026-12-28', TradeTypeId=1, IsActive=0");
        try (var transaction = store.beginTransactionContext()) {
            var local = new TaxResolver(store, transaction);
            store.execSql(transaction, "update TaxRule set IsActive=-1");
            store.execSql(transaction, "update TaxJurisdiction set IsActive=0 where Id='g'");
            assertTrue(local.resolve(args).components().isEmpty());
            store.execSql(transaction, "update TaxJurisdiction set IsActive=2 where Id='g'");
            assertEquals(1, local.resolve(args).components().size());
            args.setTradeType(TradeType.Purchases);
            assertTrue(local.resolve(args).components().isEmpty());
            args.setTradeType(TradeType.Sales);
            args.setTradeDate(args.tradeDate().plusDays(1));
            assertTrue(local.resolve(args).components().isEmpty());
            args.setTradeDate(args.tradeDate().minusDays(2));
            assertTrue(local.resolve(args).components().isEmpty());
            args.setTradeDate(args.tradeDate().plusDays(1));
            store.execSql(transaction, "update TaxRate set IsActive=0");
            assertTrue(local.resolve(args).components().isEmpty());
            transaction.rollback();
        }
        assertTrue(resolver.resolve(args).components().isEmpty());
    }
}
