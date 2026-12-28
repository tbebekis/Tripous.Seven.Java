/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

import minierp.common.*;
import tripous.Strings;
import tripous.Sys;
import tripous.data.*;

/** Resolves indirect taxes from active jurisdictions, rates and rules for a trade line. */
public class TaxResolver implements ITaxResolver {
    private final SqlStore store;
    private final SqlTransactionContext transaction;

    //  ● Jurisdictions
    /** Reads optional identifiers and address criteria consistently across providers. */
    private static String text(DataRow row, String name) {
        return row == null ? "" : Objects.toString(row.get(name), "");
    }
    /** Matches an exact postal code or a prefix followed by an asterisk. */
    private static boolean matchesPostalCode(String pattern, String code) {
        if (Strings.isBlank(pattern)) {
            return true;
        }
        if (Strings.isBlank(code)) {
            return false;
        }
        return pattern.endsWith("*") ? code.regionMatches(true, 0, pattern, 0, pattern.length() - 1)
                : Strings.isSameText(pattern, code);
    }
    /** Scores matching criteria, giving postal code precedence over region. */
    private static int specificity(DataRow row, PersonAddress address) {
        String region = text(row, "RegionCode");
        String pattern = text(row, "PostalCodePattern");
        if (!Strings.isSameText(text(row, "CountryId"), address.countryId())
                || (!Strings.isBlank(region) && !Strings.isSameText(region, address.region()))
                || !matchesPostalCode(pattern, address.postalCode())) {
            return 0;
        }
        return 1 + (Strings.isBlank(region) ? 0 : 10) + (Strings.isBlank(pattern) ? 0 : 100);
    }
    /** Finds an active jurisdiction by ID or returns null. */
    private static DataRow findJurisdiction(List<DataRow> jurisdictions, String id) {
        if (!Strings.isBlank(id)) {
            for (var row : jurisdictions) {
                if (Strings.isSameText(text(row, "Id"), id)) {
                    return row;
                }
            }
        }
        return null;
    }
    /** Reads the numeric type used to break ties between matching addresses. */
    private static int jurisdictionType(DataRow row) {
        return ((Number) row.get("JurisdictionTypeId")).intValue();
    }
    /** Prefers an active explicit ID, then the most specific address match. */
    private static DataRow resolveJurisdiction(List<DataRow> jurisdictions, String id, PersonAddress address) {
        var best = findJurisdiction(jurisdictions, id);
        if (best != null || address == null || Strings.isBlank(address.countryId())) {
            return best;
        }
        int bestScore = 0;
        for (var row : jurisdictions) {
            int score = specificity(row, address);
            if (score > bestScore || (score == bestScore && best != null && jurisdictionType(row) > jurisdictionType(best))) {
                best = row;
                bestScore = score;
            }
        }
        return best;
    }
    /** Collects the jurisdiction and active ancestors, stopping at a missing or repeated ID. */
    private static Set<String> path(List<DataRow> jurisdictions, DataRow row) {
        var ids = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        while (row != null) {
            String id = text(row, "Id");
            if (Strings.isBlank(id) || !ids.add(id)) {
                break;
            }
            row = findJurisdiction(jurisdictions, text(row, "ParentId"));
        }
        return ids;
    }

    //  ● Rule selection
    /** Keeps explicit matches when available without changing priority order. */
    private static void preferExplicit(List<DataRow> rules, String column) {
        if (rules.stream().anyMatch(row -> !Strings.isBlank(text(row, column)))) {
            rules.removeIf(row -> Strings.isBlank(text(row, column)));
        }
    }
    /** Applies destination-zone rules only between different jurisdictions in the same zone. */
    private static List<DataRow> selectRules(List<DataRow> jurisdictions, DataTable tblRules,
                                             DataRow origin, DataRow destination) {
        var origins = path(jurisdictions, origin);
        var destinations = path(jurisdictions, destination);
        var rules = new ArrayList<DataRow>();
        if (origin == null && destination == null) {
            return rules;
        }
        for (var rule : tblRules.rows()) {
            String from = text(rule, "OriginTaxJurisdictionId");
            String to = text(rule, "DestinationTaxJurisdictionId");
            if ((!Strings.isBlank(from) && !origins.contains(from))
                    || (!Strings.isBlank(to) && !destinations.contains(to))) {
                continue;
            }
            var target = findJurisdiction(jurisdictions, to);
            if (target != null && jurisdictionType(target) == TaxJurisdictionType.TaxZone.value()
                    && (origin == null || destination == null || !origins.contains(to)
                    || Strings.isSameText(text(origin, "Id"), text(destination, "Id")))) {
                continue;
            }
            rules.add(rule);
        }
        preferExplicit(rules, "DestinationTaxJurisdictionId");
        preferExplicit(rules, "OriginTaxJurisdictionId");
        return rules;
    }
    /** Loads active jurisdictions in the caller's transaction when supplied. */
    private DataTable loadJurisdictions() throws SQLException {
        String sql = """
                select Id, ParentId, CountryId, JurisdictionTypeId, RegionCode, PostalCodePattern
                from TaxJurisdiction
                where IsActive <> 0
                """;
        return transaction == null ? store.select(sql) : store.select(transaction, sql);
    }
    /** Loads applicable rates and clauses in calculation order, including both date boundaries. */
    private DataTable loadRules(TaxResolveArgs args) throws SQLException {
        String sql = """
                select R.Id, R.OriginTaxJurisdictionId, R.DestinationTaxJurisdictionId,
                       R.TaxRateId, R.TaxClauseId, R.TaxCalculationTypeId, R.IsExempt, R.IsReverseCharge,
                       Rate.TaxPercent as TaxRatePercent, C.ClauseText
                from TaxRule R
                inner join TaxRate Rate on Rate.Id = R.TaxRateId
                left join TaxClause C on C.Id = R.TaxClauseId
                where R.IsActive <> 0 and Rate.IsActive <> 0
                  and R.TaxBusinessGroupId = :TaxBusinessGroupId
                  and R.TaxProductGroupId = :TaxProductGroupId
                  and (R.TradeTypeId = 0 or R.TradeTypeId = :TradeTypeId)
                  and (R.ValidFrom is null or R.ValidFrom <= :TradeDate)
                  and (R.ValidTo is null or R.ValidTo >= :TradeDate)
                order by R.Priority, R.Id
                """;
        var params = new SqlParams()
                .add("TaxBusinessGroupId", args.taxBusinessGroupId())
                .add("TaxProductGroupId", args.taxProductGroupId())
                .add("TradeTypeId", args.tradeType().value())
                .add("TradeDate", args.tradeDate() == null ? LocalDate.now() : args.tradeDate().toLocalDate());
        return transaction == null ? store.select(sql, params) : store.select(transaction, sql, params);
    }

    //  ● Calculation
    /** Rounds at document precision, including negative midpoints. */
    private static BigDecimal roundAmount(BigDecimal amount) {
        return amount.setScale(4, RoundingMode.HALF_UP);
    }
    /** Prefers the rule destination, resolved destination, rule origin and resolved origin in order. */
    private static String componentJurisdiction(DataRow rule, TaxResult result) {
        String id = text(rule, "DestinationTaxJurisdictionId");
        if (Strings.isBlank(id)) {
            id = result.destinationTaxJurisdictionId();
        }
        if (Strings.isBlank(id)) {
            id = text(rule, "OriginTaxJurisdictionId");
        }
        return Strings.isBlank(id) ? result.originTaxJurisdictionId() : id;
    }
    /** Calculates a component using the accumulated rounded taxes for tax-on-tax rules. */
    private static TaxComponent calculateComponent(DataRow rule, TaxResult result, BigDecimal taxable,
                                                    BigDecimal previousTax) {
        var type = TaxCalculationType.fromValue(((Number) rule.get("TaxCalculationTypeId")).intValue());
        var base = type == TaxCalculationType.TaxOnTax ? roundAmount(taxable.add(previousTax)) : taxable;
        var rate = new BigDecimal(rule.get("TaxRatePercent").toString());
        var component = new TaxComponent();
        component.setTaxRuleId(text(rule, "Id"));
        component.setTaxRateId(text(rule, "TaxRateId"));
        component.setTaxJurisdictionId(componentJurisdiction(rule, result));
        component.setTaxClauseId((String) rule.get("TaxClauseId"));
        component.setTaxClauseText((String) rule.get("ClauseText"));
        component.setSequenceNo(result.components().size() + 1);
        component.setTaxCalculationType(type);
        component.setTaxRatePercent(rate);
        component.setTaxableAmount(base);
        component.setIsExempt(Sys.toBoolean(rule.get("IsExempt")));
        component.setIsReverseCharge(Sys.toBoolean(rule.get("IsReverseCharge")));
        component.setTaxAmount(component.isExempt() || component.isReverseCharge()
                ? BigDecimal.ZERO : roundAmount(base.multiply(rate).movePointLeft(2)));
        return component;
    }

    //  ● Construction
    /** Uses the document store without an existing transaction. */
    public TaxResolver(SqlStore store) {
        this(store, null);
    }
    /** Borrows the caller's transaction without completing or closing it. */
    public TaxResolver(SqlStore store, SqlTransactionContext transaction) {
        this.store = Objects.requireNonNull(store, "store");
        this.transaction = transaction;
    }

    //  ● Resolution
    /** Resolves both addresses and returns the ordered components and effective tax percentage. */
    @Override
    public TaxResult resolve(TaxResolveArgs args) throws SQLException {
        Objects.requireNonNull(args, "args");
        var result = new TaxResult();
        var taxable = args.taxableAmount();
        if (taxable.signum() == 0 || Strings.isBlank(args.taxBusinessGroupId())
                || Strings.isBlank(args.taxProductGroupId())) {
            return result;
        }
        try (var tblJurisdictions = loadJurisdictions(); var tblRules = loadRules(args)) {
            var jurisdictions = tblJurisdictions.rows();
            var origin = resolveJurisdiction(jurisdictions, args.originTaxJurisdictionId(), args.originAddress());
            var destination = resolveJurisdiction(jurisdictions, args.destinationTaxJurisdictionId(), args.destinationAddress());
            result.setOriginTaxJurisdictionId(text(origin, "Id"));
            result.setDestinationTaxJurisdictionId(text(destination, "Id"));
            var total = BigDecimal.ZERO;
            for (var rule : selectRules(jurisdictions, tblRules, origin, destination)) {
                var component = calculateComponent(rule, result, taxable, total);
                result.components().add(component);
                total = total.add(component.taxAmount());
            }
            result.setTaxAmount(roundAmount(total));
            result.setTaxPercent(total.movePointRight(2).divide(taxable, 4, RoundingMode.HALF_UP));
            result.setIsExempt(!result.components().isEmpty() && result.components().stream().allMatch(TaxComponent::isExempt));
            result.setIsReverseCharge(result.components().stream().anyMatch(TaxComponent::isReverseCharge));
            return result;
        }
    }
}
