# MiniCrm.WebApi

The Spring Boot host runs on JDK 25 with embedded Tomcat. This module supplies Spring MVC to the shared web helpers in `samples-shared-web`. The server uses Tripous logging, MiniCrm.Lib and Tripous.RemoteOps without JavaFX.

## Local development

Run these commands from the repository root. The setup script uses Bash, OpenSSL and the JDK keytool. Run it once per development account.

```bash
Samples/MiniCrm/MiniCrm.WebApi/setup-dev-https.sh
mvn -pl :minicrm-webapi -am install
mvn -pl :minicrm-webapi spring-boot:run -Dspring-boot.run.profiles=development
```

In IntelliJ, reload Maven and select **Mini CRM Web API - Development**. The configuration builds the local dependencies before launching the server. Development binds to loopback at `https://localhost:8443/`. Stop the server before launching a second instance on the same port.

After startup, the development profile opens the home page in the default browser on the server machine. Production leaves the browser closed. Override either default with `minicrm.open-browser=true` or `minicrm.open-browser=false` in Spring configuration. The URL uses localhost and the actual HTTPS port. If the launcher fails, the server logs a warning and keeps running.

The script creates owner-only files in `~/.config/tripous/minicrm-java-tls/`.

- `server.p12` and `server.properties` belong to the server. Keep both private.
- `client.p12` holds just the trusted localhost certificate. The Java client reads its password from `client.pass`.
- `localhost.pem` is the public certificate for command-line checks.

The certificate covers localhost and 127.0.0.1 for 365 days. The script refuses to overwrite an existing directory. To renew it, move the directory aside, rerun setup and restart the local server and clients. The script leaves browser, system and JDK trust settings unchanged. A browser may warn about the self-signed certificate.

## Database and first run

The server uses the MiniCrm.Lib schema and account services. Supply Spring configuration externally. The following environment variables are supported.

| Variable | Purpose |
| --- | --- |
| `MINICRM_CONNECTION_STRING` | Optional explicit Tripous connection string. For local SQLite use `Data Source=/absolute/path/mini-crm.db3`. |
| `MINICRM_DB_SERVER_TYPE` | Sqlite (default), PostgreSql, MySql, Firebird, MsSql or Oracle. |
| `MINICRM_LOAD_SAMPLE_DATA` | Seed the CRM demo records and CUSTOMER number series. Defaults to false. The IntelliJ Development configuration enables it for demo databases. |
| `MINICRM_BOOTSTRAP_USER_NAME` | Optional first administrator login. |
| `MINICRM_BOOTSTRAP_FULL_NAME` | Optional first administrator display name. |
| `MINICRM_BOOTSTRAP_PASSWORD` | Optional first administrator password. |

Use the IntelliJ sample configuration only with demo databases. For your own data, leave sample loading disabled and provision the CUSTOMER number series separately.

### Installation in either profile

Keep the service local during installation. Set `SERVER_ADDRESS=127.0.0.1` when deploying on the host. Complete setup and verify sign-in **before** enabling a reverse proxy or publishing the service. Only a direct HTTPS request with a loopback listener address, loopback peer and local Host is eligible for interactive setup. Forwarding headers disqualify the request.

The host first checks explicit configuration, then the saved connection in `mini-crm.db3.connections.json`, then an existing `mini-crm.db3`. Both files belong to the current profile's application directory. On Linux the default locations are `~/.config/Tripous.MiniCrm.Java.WebApi.Development/` and `~/.config/Tripous.MiniCrm.Java.WebApi/`. Protect the connection file as a secret.

Open the HTTPS root to check the current step.

1. **Database setup required** — Supply or confirm the connection locally. A missing database waits for confirmation unless a connection and complete bootstrap settings are available.
2. **Administrator setup required** — The database is prepared and its account table is empty. Create the first God locally or supply all three bootstrap settings and restart.
3. **Ready** — Sign in with an existing account. If administrator access has been lost, recover the account. Bootstrap cannot replace existing users.

For unattended setup, supply the connection and all three bootstrap settings through a secret store. The trimmed user name and full name must be nonempty and at most 64 and 96 characters respectively. The password must contain a non-whitespace character. Remove the bootstrap values after installation. Missing or partial settings leave the host running. Database preparation errors still stop startup.

## API routes

Send JSON bodies as UTF-8 with `Content-Type: application/json`. Supply access credentials in the `Authorization: Bearer <access-token>` header.

| Method | Path | Request and result |
|---|---|---|
| GET | `/api/startup` | Returns the next startup step. Anonymous requests are allowed. An invalid authorization header returns 401. |
| POST | `/api/startup/database` | Send `ServerType` and `ConnectionString`, or an empty object to confirm a configured connection. Returns 204. |
| POST | `/api/startup/first-account` | Send `UserName`, `FullName` and `Password`. Returns the initial tokens or 409 if the first account cannot be created. |
| GET | `/api/login/cultures` | Returns the enabled culture codes in login order. |
| POST | `/api/login` | Send `UserName`, `Password` and optional `CultureCode`. Returns tokens, 400 for an unsupported culture or 401 for rejected credentials. |
| POST | `/api/refresh` | Send `RefreshToken` once and replace both tokens. Replay revokes the session. |
| POST | `/api/logout` | Supply the access token to revoke the session. Returns 204. |
| POST | `/api/operations` | Supply the access token and a remote request with a GUID `Id`, `OperationName`, `ClientType` and `Params`. Check `IsSuccess` even on HTTP 200. |

Both setup POST routes return 403 for ineligible clients. A token response contains `AccessToken`, `RefreshToken` and `ExpiresIn` in seconds. See [API sessions](../../ReadMe.md#api-sessions).

The operations route uses the authenticated account from the database. When SQL logging is enabled, Admin and God can request statement text by setting `IncludeSqlLog` to the JSON boolean `true` in `Params`. The response can include up to 64,000 characters in `SqlStatements` for that operation.

## Mini CRM operations

Use these names in the `OperationName` property of requests to `POST /api/operations`. The host supplies the authenticated user and session.

| Operation | Parameters and behavior |
|---|---|
| `App.GetDesktopRegistry` | Returns the desktop definitions and commands permitted for the current account. |
| `App.ConnectionInfo` | Returns only `Name`, `Provider` and `CommandTimeout` for Admin and God. |
| `App.ToggleLogSql` | Admin or God toggles server-wide SQL logging and receives `Enabled`. |
| `AppUser.Create` | Admin or God supplies `UserName`, `FullName` and `Password`. |
| `AppUser.ChangePassword` | Supply `CurrentPassword` and `NewPassword`. Only the initiating session remains active for the account. |
| `AppUser.ResetPassword` | Admin or God supplies `UserId` and `NewPassword`. Only God can reset a God account. All sessions of the target account are revoked. |
| `Settings.Load` | Returns the editable settings packet under `Settings`. |
| `Settings.Save` | Supply a `Changes` object containing `Scope` and `Values`. |
| `App.GetStringResources` | Returns `StringResources`, `CultureCode`, `UserLevel` and `CanEditTranslations`. |
| `App.ResourceTranslations.Load` | Returns `Table` and `Languages` with column names, language IDs and read-only flags. |
| `App.ResourceTranslations.Save` | Supply `LanguageId`, `ResKey` and `ResValue`. Only active non-English languages are editable. A blank value clears that translation. |
| `App.ResourceTranslations.Delete` | Supply `ResKey` to remove that key across all languages. |

The three translation editor operations require Admin or God. Password writes and session revocations share a transaction.

### Remote desktop registry

Call `App.GetDesktopRegistry` with an empty `Params` object. The response has two separate properties. `Registry` contains `Forms`, `Modules`, `Lookups` and `Locators` for `DesktopSessionRegistry.loadJson()`. `Commands` contains desktop command definitions. The host checks access on every request and includes references from all levels of detail tables. The packet omits SQL, server class names and initial filter values. The Web API has no JavaFX dependency.

## Session cleanup

The first cleanup runs one hour after scheduling and repeats hourly. If the database is not ready, the worker skips that run. It removes expired or revoked sessions in batches of up to 100 using one UTC cutoff per run. A failed batch leaves earlier commits intact. The worker logs the failure under `SessionCleanup` and retries at the next interval. Shutdown stops the loop between batches.

## Verification

With the development server running, use either check from the repository root.

```bash
java Tests/MiniCrm.WebApi/HttpsTest.java
curl --cacert "$HOME/.config/tripous/minicrm-java-tls/localhost.pem" -i https://localhost:8443/health/ready
```

The Java check opens the home page and verifies the readiness response with the client truststore. GET /health/ready returns 204 when the HTTPS host is up. It does not check database readiness. The home page reports Ready once the database has accounts. Until the database and first account are prepared, requests under /api outside the /api/startup subtree receive HTTP 503. Responses use Cache-Control no-store. The Maven test `ApiEndpointsTest` exercises all eight routes over loopback HTTPS using a temporary certificate and SQLite database.

## Production

The executable JAR defaults to the production profile. Supply `MINICRM_TLS_KEYSTORE` as a file URI for a PKCS12 keystore with a private key and certificate chain for the service hostname. Provide `MINICRM_TLS_PASSWORD` through the deployment's secret management. Keep production credentials and keys outside the repository. Never deploy the development certificate. Set `SERVER_PORT` to override 8443.

```bash
java --enable-native-access=ALL-UNNAMED -jar Samples/MiniCrm/MiniCrm.WebApi/target/minicrm-webapi-0.1.0-SNAPSHOT.jar
```

Use a single profile. The host requires HTTPS at Tomcat and rejects forwarded requests for interactive setup. Both profiles use the same artifact.

## Data protection

The host registers a persistent provider for `MiniCrm.WebApi`. When the database is ready at startup, the host preloads the key ring and creates a Tink key if needed. If preloading fails, the host logs a warning and retries on first use. During initial installation, the first protection operation loads the keys after database setup. Certificate configuration errors still stop startup.

Keys expire 90 days after creation. The first operation in the final two days prepares a successor. Hosts refresh the cached ring on first use after 24 hours or at the next preparation or activation boundary, whichever comes first. The successor becomes primary when its predecessor expires. If the application was idle throughout the preparation period, the next operation after expiry creates and activates a key immediately. Earlier keys remain available to read existing tokens. All hosts using the same database must use the same key protection settings. Upgrade hosts together before the first early rotation. Older versions reject keys created less than 90 days apart.

Before first use, set `MINICRM_KEY_CERTIFICATE_PATH` to an absolute filesystem path to a dedicated PKCS12 file containing one RSA private key (at least 2048 bits) and its certificate. Supply `MINICRM_KEY_CERTIFICATE_PASSWORD` through secret configuration. Use a separate certificate for HTTPS. Back up the key file and its credentials separately from the database.

Without a key certificate, the sample stores **unencrypted keys** in the database. Use certificate protection in production. Changing storage mode or replacing the key pair requires a separate migration. A missing or mismatched certificate cannot unlock existing encrypted keys. Renew the certificate before expiry with the same key pair. The Java XML entries in `DataProtectionKey` are specific to Tink.

## Logging

Spring and Tomcat report to the console. Tripous writes application events to timestamped files ending in `MiniCrm.WebApi.log` in the application's Logs directory. On Linux this defaults to `~/.config/Tripous.MiniCrm.Java.WebApi.Development/Logs` for development and `~/.config/Tripous.MiniCrm.Java.WebApi/Logs` for production, subject to XDG_CONFIG_HOME. No database log listener is registered.
