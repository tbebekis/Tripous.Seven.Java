# Samples

Start with the [Desktop Demos](../Desktop%20Demos/ReadMe.md) for individual Tripous features. The samples combine those features in business applications.

1. [Mini CRM](MiniCrm/ReadMe.md) covers customers, contacts and activities.

## Shared libraries

- [Shared](Shared) builds `samples-shared`. Its only direct dependency is `tripous-data`. Each sample registers `SessionSchema.registerSessionTables(version)` once in its application schema for all hosts. Use Mini CRM version 1 and Mini ERP version 2.
- [SharedWeb](SharedWeb) builds `samples-shared-web`. It depends on `samples-shared` and contains the web hosts' first-account, local installation and API status helpers. The web hosts supply Spring MVC. Desktop applications do not depend on this module.
