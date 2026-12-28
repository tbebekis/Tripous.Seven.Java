# Samples

Start with the [Desktop Demos](../Desktop%20Demos/ReadMe.md) for individual Tripous features. The samples combine those features in business applications.

1. [Mini CRM](MiniCrm/ReadMe.md) covers customers, contacts and activities.
2. Mini ERP includes [shared business contracts](MiniErp/MiniErp.Common/ReadMe.md) and the [database schema](MiniErp/MiniErp.Lib/ReadMe.md).

## Shared libraries

- [Shared](Shared) builds `samples-shared`. Its only direct dependency is `tripous-data`. Each sample registers `SessionSchema.registerSessionTables(version)` once in its application schema for all hosts. Use Mini CRM version 1 and Mini ERP version 2.
- [SharedWeb](SharedWeb) builds `samples-shared-web`. It depends on `samples-shared` and contains the web hosts' first-account, local installation, API status and data protection helpers. The web hosts supply Spring MVC. Desktop applications do not depend on this module.

## Data protection

`DataProtectionProvider.createEphemeral("MiniCrm.WebApi")` creates a fresh in-memory key for isolated use. Create separate protectors with `MiniCrm.Access.v1` and `MiniCrm.Refresh.v1`. Google Tink authenticates the application name and purpose with each AES-256-GCM ciphertext. Tokens use unpadded Base64 URL encoding. An ephemeral provider cannot recover tokens from a previous instance. Web hosts use a shared [database key repository](MiniCrm/MiniCrm.WebApi/ReadMe.md#data-protection) instead. The Web API registers the session service lazily so initial installation can run without a database.

## API sessions

`ApiSessions.login()` writes the session in the same transaction as the account login. `createSession()` accepts an already authenticated profile. Both return a `TokenResponse` with `AccessToken`, `RefreshToken` and `ExpiresIn` (seconds). Keep both credentials out of logs.

Access lasts up to 15 minutes within a fixed eight-hour session. `authenticate()` checks the current account and session in the database on each request. It returns the verified token and a fresh user context, or null for rejected credentials. `revoke()` ends that session.

Call `refresh()` once per refresh token and replace both credentials together. Serialize refresh requests per session. Replaying a spent refresh token revokes the entire session, including tokens issued by a concurrent successful refresh.
