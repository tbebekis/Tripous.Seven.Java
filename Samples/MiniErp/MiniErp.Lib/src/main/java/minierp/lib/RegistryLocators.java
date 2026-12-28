/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.util.EnumSet;

import minierp.common.TradeStatus;
import tripous.TypeStore;
import tripous.data.*;

/** Registers the partner, product, document and settlement searches. */
final class RegistryLocators {
    //  ● Definitions
    /** Declares a string key and the ordered string result columns. */
    private static LocatorDef register(String name, String sql, String... fields) {
        var locator = DataRegistry.addLocator(name).setSource(sql).setKeyField("Id");
        locator.addFields(fields);
        locator.addResultFields(fields);
        return locator;
    }
    /** Restricts active people to a specific role when one is supplied. */
    private static void registerPerson(String name, String roleCode) {
        String sql = roleCode == null ? "select Id, Code, Name from Person where IsActive <> 0" : """
                select P.Id, P.Code, P.Name
                from Person P
                inner join PersonRole PR on PR.PersonId = P.Id
                inner join PersonRoleType PRT on PRT.Id = PR.RoleTypeId
                where P.IsActive <> 0 and PRT.Code = '%s'
                """.formatted(roleCode);
        register(name, sql, "Id", "Code", "Name").setForm("Person").addSearchFields("Code", "Name");
    }
    /** Registers an exact key and a searchable document code. */
    private static LocatorDef registerDocument(String table, String codeField, String form) {
        var locator = register(table, "select Id, " + codeField + " from " + table, "Id", codeField);
        locator.setForm(form);
        locator.addSearchFields(codeField);
        return locator;
    }
    /** Deducts settlements from posted payments that have not been cancelled. */
    private static void registerSettlement() {
        TypeStore.register(PaymentSettlementFinanceMovementLocator.class);
        var locator = DataRegistry.addLocator("PaymentSettlementFinanceMovement")
                .setClassName(PaymentSettlementFinanceMovementLocator.class.getName())
                .setKeyField("Id")
                .setSource("""
                        select M.Id, M.DocumentCode, M.DocumentDate, M.Amount, M.Amount - coalesce(S.Paid, 0) as OpenAmount
                        from FinanceMovement M
                        left join (
                            select S.FinanceMovementId, sum(S.Amount) as Paid
                            from PaymentSettlement S join Payment P on P.Id = S.PaymentId
                            where P.StatusId = %d and (P.IsCancelled is null or P.IsCancelled = 0)
                            group by S.FinanceMovementId
                        ) S on S.FinanceMovementId = M.Id
                        where :ByKey = 1 or (
                            M.SourceTable = 'Trade' and M.TradeTypeId = :PartnerTradeType and M.Direction = :Direction
                            and M.PersonId = :PartnerId and M.CurrencyId = :CurrencyId and M.CancellationMovementId is null
                            and M.Amount > coalesce(S.Paid, 0)
                        )
                        """.formatted(TradeStatus.Posted.value()));
        locator.addFields("Id", "DocumentCode");
        locator.add("DocumentDate", DataFieldType.Date);
        locator.add("Amount", DataFieldType.Decimal);
        locator.add("OpenAmount", DataFieldType.Decimal);
        locator.addResultFields("Id", "DocumentCode", "DocumentDate", "Amount", "OpenAmount");
        locator.addSearchFields("DocumentCode");
    }

    //  ● Construction
    /** Prevents construction of this utility class. */
    private RegistryLocators() {
    }

    //  ● Registration
    /** Registers active partners by role and products by code, name or barcode. */
    static void registerVersion1() {
        registerPerson("Supplier", "SUP");
        registerPerson("Employee", "EMP");
        registerPerson("Customer", "CUS");
        registerPerson("Manager", "MGR");
        registerPerson("Carrier", "CAR");
        register("Product", "select Id, Code, Name, Barcode from Product where IsActive <> 0",
                "Id", "Code", "Name", "Barcode").setForm("Product").addSearchFields("Code", "Name", "Barcode");
    }
    /** Registers document and movement references and payment settlement searches. */
    static void registerVersion2() {
        registerDocument("Trade", "Code", "SalesOrder");
        registerDocument("Payment", "Code", "CustomerReceipt");
        registerDocument("StockTrade", "Code", "StockTrade");
        registerDocument("StockCount", "Code", "StockCount");
        registerDocument("JournalEntry", "Code", "JournalEntry");
        registerDocument("FinanceMovement", "DocumentCode", "FinanceMovement");
        registerDocument("StockMovement", "DocumentCode", "StockMovement")
                .setAllowedActions(EnumSet.of(LocatorActions.ShowList, LocatorActions.View));
        registerPerson("Person", null);
        register("TradeLine", "select Id, ProductCode, ProductName, UnitOfMeasureName from TradeLine",
                "Id", "ProductCode", "ProductName", "UnitOfMeasureName").addSearchFields("ProductCode", "ProductName");
        registerSettlement();
    }
}
