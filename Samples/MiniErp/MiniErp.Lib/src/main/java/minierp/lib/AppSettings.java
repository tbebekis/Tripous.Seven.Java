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

/** Registers Mini ERP commercial settings shared by application hosts. */
public final class AppSettings {
    public static final String DefaultFinancePaymentMethod = "Finance.DefaultPaymentMethod";
    public static final String DefaultFinanceBankAccount = "Finance.DefaultCompanyBankAccount";

    //  ● Finance
    /** Registers a system selector whose empty value allows automatic account or method selection. */
    private static void registerFinanceDefault(String name, String title, String lookup, String sql) {
        DataRegistry.addLookup(lookup).setSqlText(sql).setValueField("Id").setDisplayField("Name");
        var def = DataRegistry.addConfigProperty(name);
        def.setTitleKey(title);
        def.setGroupName("Finance").setKind(ConfigValueKind.Lookup).setTypeName(lookup)
                .setScopes(EnumSet.of(ConfigScope.System)).setDefaultValue("");
    }

    //  ● Construction
    /** Prevents construction of this utility class. */
    private AppSettings() {
    }

    //  ● Registration
    /** Registers the default payment method and company bank account. */
    public static void registerCommercialSettings() {
        registerFinanceDefault(DefaultFinancePaymentMethod, "Default Payment Method", "CommercialDefaultPaymentMethod",
                "select Id, Name from PaymentMethod where IsActive<>0 order by Code");
        registerFinanceDefault(DefaultFinanceBankAccount, "Default Company Bank Account", "FinanceDefaultCompanyBankAccount",
                "select Id, Name from CompanyBankAccount where IsActive<>0 order by Code");
    }
}
