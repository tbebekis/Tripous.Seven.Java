/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.common;

import java.math.BigDecimal;

/** Represents one tax component produced by a tax rule. */
public class TaxComponent {
    private String taxRuleId = "";
    private String taxRateId = "";
    private String taxJurisdictionId = "";
    private String taxClauseId = "";
    private int sequenceNo;
    private TaxCalculationType taxCalculationType = TaxCalculationType.None;
    private BigDecimal taxRatePercent = BigDecimal.ZERO;
    private BigDecimal taxableAmount = BigDecimal.ZERO;
    private BigDecimal taxAmount = BigDecimal.ZERO;
    private boolean isExempt;
    private boolean isReverseCharge;
    private String taxClauseText = "";

    //  ● Construction
    /** Initializes the default values. */
    public TaxComponent() {
    }

    //  ● Properties
    /** Tax rule identifier that produced this component. */
    public String taxRuleId() {
        return taxRuleId;
    }
    /** Sets the tax rule identifier. */
    public void setTaxRuleId(String value) {
        taxRuleId = value;
    }
    /** Tax rate identifier selected by the rule. */
    public String taxRateId() {
        return taxRateId;
    }
    /** Sets the tax rate identifier. */
    public void setTaxRateId(String value) {
        taxRateId = value;
    }
    /** Tax jurisdiction identifier that imposed this component. */
    public String taxJurisdictionId() {
        return taxJurisdictionId;
    }
    /** Sets the tax jurisdiction identifier. */
    public void setTaxJurisdictionId(String value) {
        taxJurisdictionId = value;
    }
    /** Tax clause identifier used by the component. */
    public String taxClauseId() {
        return taxClauseId;
    }
    /** Sets the tax clause identifier. */
    public void setTaxClauseId(String value) {
        taxClauseId = value;
    }
    /** Calculation order of the component. */
    public int sequenceNo() {
        return sequenceNo;
    }
    /** Sets the sequence no. */
    public void setSequenceNo(int value) {
        sequenceNo = value;
    }
    /** Calculation method used by the component. */
    public TaxCalculationType taxCalculationType() {
        return taxCalculationType;
    }
    /** Sets the tax calculation type. */
    public void setTaxCalculationType(TaxCalculationType value) {
        taxCalculationType = value;
    }
    /** Tax percentage stored as a calculation snapshot. */
    public BigDecimal taxRatePercent() {
        return taxRatePercent;
    }
    /** Sets the tax rate percent. */
    public void setTaxRatePercent(BigDecimal value) {
        taxRatePercent = value;
    }
    /** Amount on which this component was calculated. */
    public BigDecimal taxableAmount() {
        return taxableAmount;
    }
    /** Sets the taxable amount. */
    public void setTaxableAmount(BigDecimal value) {
        taxableAmount = value;
    }
    /** Calculated monetary value of this component. */
    public BigDecimal taxAmount() {
        return taxAmount;
    }
    /** Sets the tax amount. */
    public void setTaxAmount(BigDecimal value) {
        taxAmount = value;
    }
    /** Indicates that this component is tax exempt. */
    public boolean isExempt() {
        return isExempt;
    }
    /** Sets whether the tax exemption applies. */
    public void setIsExempt(boolean value) {
        isExempt = value;
    }
    /** Indicates that this component uses reverse charge. */
    public boolean isReverseCharge() {
        return isReverseCharge;
    }
    /** Sets whether reverse charge applies. */
    public void setIsReverseCharge(boolean value) {
        isReverseCharge = value;
    }
    /** Printed legal explanation stored as a calculation snapshot. */
    public String taxClauseText() {
        return taxClauseText;
    }
    /** Sets the tax clause text. */
    public void setTaxClauseText(String value) {
        taxClauseText = value;
    }
}
