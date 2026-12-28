# MiniErp.Common

The `minierp.common` module provides the business types shared by Mini ERP hosts and clients.

- `IPriceResolver` and `ITaxResolver` accept a request and return the selected price or tax breakdown. Implementations can propagate `SQLException`.
- Use `BigDecimal` for amounts, rates and quantities. A null `tradeDate` lets the resolver use today's date.
- Use `value()` and `fromValue(int)` for stored enum codes.
- `ProductUnits.getApplicableIds()` reads Tripous data rows and returns a case-insensitive set containing the base unit and active alternatives with positive conversion ratios.

Run the contract tests from the repository root with JDK 25.

```bash
mvn -pl :minierp-common -am verify
```
