/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.common;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Provides the commercial context required for price resolution. */
public class PriceResolveArgs {
    private TradeType tradeType = TradeType.None;
    private String priceListTypeId = "";
    private String personId = "";
    private String productId = "";
    private String unitOfMeasureId = "";
    private BigDecimal quantity = BigDecimal.ZERO;
    private BigDecimal unitRatio = BigDecimal.ZERO;
    private LocalDateTime tradeDate;
    private String currencyId = "";

    //  ● Construction
    /** Initializes the default values. */
    public PriceResolveArgs() {
    }

    //  ● Properties
    /** Sales or purchase transaction direction. */
    public TradeType tradeType() {
        return tradeType;
    }
    /** Sets the trade type. */
    public void setTradeType(TradeType value) {
        tradeType = value;
    }
    /** Price list type identifier selected for the document. */
    public String priceListTypeId() {
        return priceListTypeId;
    }
    /** Sets the price list type identifier. */
    public void setPriceListTypeId(String value) {
        priceListTypeId = value;
    }
    /** Business party identifier used for customer-specific pricing. */
    public String personId() {
        return personId;
    }
    /** Sets the person identifier. */
    public void setPersonId(String value) {
        personId = value;
    }
    /** Product identifier. */
    public String productId() {
        return productId;
    }
    /** Sets the product identifier. */
    public void setProductId(String value) {
        productId = value;
    }
    /** Transaction unit of measure identifier. */
    public String unitOfMeasureId() {
        return unitOfMeasureId;
    }
    /** Sets the unit of measure identifier. */
    public void setUnitOfMeasureId(String value) {
        unitOfMeasureId = value;
    }
    /** Quantity used for quantity-break pricing. */
    public BigDecimal quantity() {
        return quantity;
    }
    /** Sets the quantity. */
    public void setQuantity(BigDecimal value) {
        quantity = value;
    }
    /** Number of base units in one transaction unit. */
    public BigDecimal unitRatio() {
        return unitRatio;
    }
    /** Sets the unit ratio. */
    public void setUnitRatio(BigDecimal value) {
        unitRatio = value;
    }
    /** Transaction date used for price validity selection. A null date lets the resolver use today. */
    public LocalDateTime tradeDate() {
        return tradeDate;
    }
    /** Sets the trade date. */
    public void setTradeDate(LocalDateTime value) {
        tradeDate = value;
    }
    /** Document currency identifier. */
    public String currencyId() {
        return currencyId;
    }
    /** Sets the currency identifier. */
    public void setCurrencyId(String value) {
        currencyId = value;
    }
}
