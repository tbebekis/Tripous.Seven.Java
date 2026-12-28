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

/** Provides the commercial, geographic, and monetary context required for tax resolution. */
public class TaxResolveArgs {
    private String tradeId = "";
    private String tradeLineId = "";
    private String documentTypeId = "";
    private TradeType tradeType = TradeType.None;
    private LocalDateTime tradeDate;
    private String personId = "";
    private String taxBusinessGroupId = "";
    private String productId = "";
    private String taxProductGroupId = "";
    private String originTaxJurisdictionId = "";
    private String destinationTaxJurisdictionId = "";
    private PersonAddress originAddress = new PersonAddress();
    private PersonAddress destinationAddress = new PersonAddress();
    private BigDecimal taxableAmount = BigDecimal.ZERO;

    //  ● Construction
    /** Initializes the default values. */
    public TaxResolveArgs() {
    }

    //  ● Properties
    /** Commercial document identifier, when available. */
    public String tradeId() {
        return tradeId;
    }
    /** Sets the trade identifier. */
    public void setTradeId(String value) {
        tradeId = value;
    }
    /** Commercial document line identifier, when available. */
    public String tradeLineId() {
        return tradeLineId;
    }
    /** Sets the trade line identifier. */
    public void setTradeLineId(String value) {
        tradeLineId = value;
    }
    /** Document type identifier. */
    public String documentTypeId() {
        return documentTypeId;
    }
    /** Sets the document type identifier. */
    public void setDocumentTypeId(String value) {
        documentTypeId = value;
    }
    /** Sales or purchase transaction direction. */
    public TradeType tradeType() {
        return tradeType;
    }
    /** Sets the trade type. */
    public void setTradeType(TradeType value) {
        tradeType = value;
    }
    /** Transaction date used for effective tax rule selection. A null date lets the resolver use today. */
    public LocalDateTime tradeDate() {
        return tradeDate;
    }
    /** Sets the trade date. */
    public void setTradeDate(LocalDateTime value) {
        tradeDate = value;
    }
    /** Business party identifier. */
    public String personId() {
        return personId;
    }
    /** Sets the person identifier. */
    public void setPersonId(String value) {
        personId = value;
    }
    /** Business party tax classification identifier. */
    public String taxBusinessGroupId() {
        return taxBusinessGroupId;
    }
    /** Sets the tax business group identifier. */
    public void setTaxBusinessGroupId(String value) {
        taxBusinessGroupId = value;
    }
    /** Product identifier. */
    public String productId() {
        return productId;
    }
    /** Sets the product identifier. */
    public void setProductId(String value) {
        productId = value;
    }
    /** Product tax classification identifier. */
    public String taxProductGroupId() {
        return taxProductGroupId;
    }
    /** Sets the tax product group identifier. */
    public void setTaxProductGroupId(String value) {
        taxProductGroupId = value;
    }
    /** Explicit or previously resolved origin tax jurisdiction identifier. */
    public String originTaxJurisdictionId() {
        return originTaxJurisdictionId;
    }
    /** Sets the origin tax jurisdiction identifier. */
    public void setOriginTaxJurisdictionId(String value) {
        originTaxJurisdictionId = value;
    }
    /** Explicit or previously resolved destination tax jurisdiction identifier. */
    public String destinationTaxJurisdictionId() {
        return destinationTaxJurisdictionId;
    }
    /** Sets the destination tax jurisdiction identifier. */
    public void setDestinationTaxJurisdictionId(String value) {
        destinationTaxJurisdictionId = value;
    }
    /** Origin address used when the origin jurisdiction must be resolved. */
    public PersonAddress originAddress() {
        return originAddress;
    }
    /** Sets the origin address. */
    public void setOriginAddress(PersonAddress value) {
        originAddress = value;
    }
    /** Destination address used when the destination jurisdiction must be resolved. */
    public PersonAddress destinationAddress() {
        return destinationAddress;
    }
    /** Sets the destination address. */
    public void setDestinationAddress(PersonAddress value) {
        destinationAddress = value;
    }
    /** Net line amount on which tax is calculated. */
    public BigDecimal taxableAmount() {
        return taxableAmount;
    }
    /** Sets the taxable amount. */
    public void setTaxableAmount(BigDecimal value) {
        taxableAmount = value;
    }
}
