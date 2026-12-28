# MiniErp.Lib

## Database schema

Register the connection with Tripous, then execute the system and application schemas in order.

```java
SystemSchema.register(connectionName).execute();
Registry.registerSchemas(connectionName).execute();
```

All Mini ERP hosts use the same schema domain, `MiniErp`. Version 1 uses portable identifiers including `AssetMaintenance.MaintenanceDate` and `TaxRate.TaxPercent`. Version 2 uses the connection's SQL provider for the upgrade.

- Version 1 creates 64 master tables, seven numbering series, the initial company and the role and contact types.
- Version 2 adds 21 business tables, the shared session and data protection tables, 39 numbering series and 18 document types.

Version 2 moves sales and purchase defaults from `ProductUnitOfMeasure` to `Product`. Each default is selected independently from active links with a nonzero flag and a positive ratio. The lowest eligible link ID wins. Missing defaults remain null. The upgrade removes both flags after copying their values.

Firebird needs the new columns committed before the update can reference them. Use a 32 KiB page size for UTF-8 databases, as the Java provider does when creating a database.

## Tax resolution

Use `new TaxResolver(store).resolve(args)` for a single trade line. Pass an existing transaction to `new TaxResolver(store, transaction)` to include uncommitted changes. The caller retains responsibility for commit and rollback.

An active explicit jurisdiction takes precedence over an address match. Rules can match an ancestor of either jurisdiction. The resolver prefers explicit destinations first and then explicit origins. It applies the remaining rules in ascending priority and ID order. A tax-on-tax rule includes all preceding rounded taxes in its base. Amounts and the effective percentage use four decimal places with midpoint ties rounded away from zero.

## Tests

Run `mvn -pl :minierp-lib -am verify` from the repository root with JDK 25. The tests install and upgrade disposable SQLite databases and inspect the migration SQL for all six providers.
