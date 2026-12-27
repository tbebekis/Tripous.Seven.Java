# Samples

Start with the [Desktop Demos](../Desktop%20Demos/ReadMe.md) for individual Tripous features. The samples combine those features in business applications.

1. [Mini CRM](MiniCrm/ReadMe.md) covers customers, contacts and activities.

## Shared libraries

- [Shared](Shared) builds `samples-shared`. Its only direct dependency is `tripous-data`. Each sample registers `SessionSchema.registerSessionTables(version)` once in its application schema for all hosts. Use Mini CRM version 1 and Mini ERP version 2.
- [SharedWeb](SharedWeb) builds `samples-shared-web`. It depends on `samples-shared` and contains the web hosts' first-account, local installation, API status and data protection helpers. The web hosts supply Spring MVC. Desktop applications do not depend on this module.

## Data protection

`DataProtectionProvider.createEphemeral("MiniCrm.WebApi")` creates a fresh in-memory key for isolated use. Create separate protectors with `MiniCrm.Access.v1` and `MiniCrm.Refresh.v1`. Google Tink authenticates the application name and purpose with each AES-256-GCM ciphertext. Tokens use unpadded Base64 URL encoding. An ephemeral provider cannot recover tokens from a previous instance. Web hosts use a shared [database key repository](MiniCrm/MiniCrm.WebApi/ReadMe.md#data-protection) instead. The Web API does not yet issue tokens.
