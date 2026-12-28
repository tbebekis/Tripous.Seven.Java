/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.common;

import java.math.BigDecimal;

/** Contains the selected product price and its source information. */
public class PriceResult {
    private boolean isFound;
    private String priceListId = "";
    private String priceListTypeId = "";
    private String currencyId = "";
    private String discountCategoryId = "";
    private String customerId = "";
    private BigDecimal minQuantity = BigDecimal.ZERO;
    private BigDecimal unitPrice = BigDecimal.ZERO;
    private boolean isTaxIncluded;

    //  ● Construction
    /** Initializes the default values. */
    public PriceResult() {
    }

    //  ● Properties
    /** Indicates that an applicable price list row was found. */
    public boolean isFound() {
        return isFound;
    }
    /** Sets whether a price was found. */
    public void setIsFound(boolean value) {
        isFound = value;
    }
    /** Selected price list row identifier. */
    public String priceListId() {
        return priceListId;
    }
    /** Sets the price list identifier. */
    public void setPriceListId(String value) {
        priceListId = value;
    }
    /** Selected price list type identifier. */
    public String priceListTypeId() {
        return priceListTypeId;
    }
    /** Sets the price list type identifier. */
    public void setPriceListTypeId(String value) {
        priceListTypeId = value;
    }
    /** Currency identifier of the selected price list type. */
    public String currencyId() {
        return currencyId;
    }
    /** Sets the currency identifier. */
    public void setCurrencyId(String value) {
        currencyId = value;
    }
    /** Discount category associated with the selected price row. */
    public String discountCategoryId() {
        return discountCategoryId;
    }
    /** Sets the discount category identifier. */
    public void setDiscountCategoryId(String value) {
        discountCategoryId = value;
    }
    /** Customer identifier of a customer-specific price row. */
    public String customerId() {
        return customerId;
    }
    /** Sets the customer identifier. */
    public void setCustomerId(String value) {
        customerId = value;
    }
    /** Minimum quantity of the selected quantity break. */
    public BigDecimal minQuantity() {
        return minQuantity;
    }
    /** Sets the min quantity. */
    public void setMinQuantity(BigDecimal value) {
        minQuantity = value;
    }
    /** Unit price stored in the selected price row. */
    public BigDecimal unitPrice() {
        return unitPrice;
    }
    /** Sets the unit price. */
    public void setUnitPrice(BigDecimal value) {
        unitPrice = value;
    }
    /** Indicates that the stored unit price includes indirect tax. */
    public boolean isTaxIncluded() {
        return isTaxIncluded;
    }
    /** Sets whether the price includes tax. */
    public void setIsTaxIncluded(boolean value) {
        isTaxIncluded = value;
    }
}
