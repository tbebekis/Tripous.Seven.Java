/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.common;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** Contains the aggregate tax result and all individual tax components. */
public class TaxResult {
    private String originTaxJurisdictionId = "";
    private String destinationTaxJurisdictionId = "";
    private BigDecimal taxPercent = BigDecimal.ZERO;
    private BigDecimal taxAmount = BigDecimal.ZERO;
    private boolean isExempt;
    private boolean isReverseCharge;
    private List<TaxComponent> components = new ArrayList<>();

    //  ● Construction
    /** Initializes the default values. */
    public TaxResult() {
    }

    //  ● Properties
    /** Resolved origin tax jurisdiction identifier. */
    public String originTaxJurisdictionId() {
        return originTaxJurisdictionId;
    }
    /** Sets the origin tax jurisdiction identifier. */
    public void setOriginTaxJurisdictionId(String value) {
        originTaxJurisdictionId = value;
    }
    /** Resolved destination tax jurisdiction identifier. */
    public String destinationTaxJurisdictionId() {
        return destinationTaxJurisdictionId;
    }
    /** Sets the destination tax jurisdiction identifier. */
    public void setDestinationTaxJurisdictionId(String value) {
        destinationTaxJurisdictionId = value;
    }
    /** Aggregate effective tax percentage of all components. */
    public BigDecimal taxPercent() {
        return taxPercent;
    }
    /** Sets the tax percent. */
    public void setTaxPercent(BigDecimal value) {
        taxPercent = value;
    }
    /** Total calculated tax amount. */
    public BigDecimal taxAmount() {
        return taxAmount;
    }
    /** Sets the tax amount. */
    public void setTaxAmount(BigDecimal value) {
        taxAmount = value;
    }
    /** Indicates that the resolved transaction is tax exempt. */
    public boolean isExempt() {
        return isExempt;
    }
    /** Sets whether the tax exemption applies. */
    public void setIsExempt(boolean value) {
        isExempt = value;
    }
    /** Indicates that at least one component uses reverse charge. */
    public boolean isReverseCharge() {
        return isReverseCharge;
    }
    /** Sets whether reverse charge applies. */
    public void setIsReverseCharge(boolean value) {
        isReverseCharge = value;
    }
    /** Individual tax components produced by the resolver. */
    public List<TaxComponent> components() {
        return components;
    }
    /** Sets the components. */
    public void setComponents(List<TaxComponent> value) {
        components = value;
    }
}
