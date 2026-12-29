# MiniErp.WebApi

This JDK 25 Spring Boot application hosts Mini ERP over HTTPS on port 8543.
The home page reports the installation state. `GET /health/ready` returns
204 when the server is listening. Ordinary API requests return 503 until
installation completes. The home page, readiness route and startup routes remain available during setup.

## Development

From the repository root, create a localhost certificate once per developer
account using Bash, OpenSSL and the JDK keytool.

```bash
Samples/MiniErp/MiniErp.WebApi/setup-dev-https.sh
```

The script refuses to overwrite an existing directory. It creates private
server files and a separate client truststore in
`~/.config/tripous/minierp-java-tls/`. The self-signed certificate is not
automatically trusted by browsers.

Reload the Maven project in IntelliJ and run **Mini ERP Web API - Development**.
The configuration installs the required modules before starting the server.
For a command-line launch use the following commands from the repository root.

```bash
mvn -pl :minierp-webapi -am '-P!development' install
mvn -pl :minierp-webapi spring-boot:run -Dspring-boot.run.profiles=development
```

Both launch configurations use the release build of MiniErp.Lib. The Spring
profile selects the host settings independently of Maven profiles.
Development binds to loopback and opens https://localhost:8543/ in the default
browser. Set `minierp.open-browser=false` to suppress this. Check the server
with the generated public certificate while it runs.

```bash
curl --cacert "$HOME/.config/tripous/minierp-java-tls/localhost.pem" -i https://localhost:8543/health/ready
```

## Production

Production is the default Spring profile. Supply `MINIERP_TLS_KEYSTORE`
(a file URI for the server PKCS12 keystore) and `MINIERP_TLS_PASSWORD`
through the environment of **Mini ERP Web API - Production** or the executable
JAR. Keep secrets outside the repository. Set `SERVER_ADDRESS=127.0.0.1`
for local testing. The browser stays closed unless `minierp.open-browser=true`.

Tripous writes startup and shutdown events to the application's `Logs`
directory. The default Linux application folders are
`~/.config/Tripous.MiniErp.Java.WebApi.Development/` and
`~/.config/Tripous.MiniErp.Java.WebApi/`.

## Database and first account

Both profiles use the same installation steps. The host checks these sources
in order and uses the first available connection.

1. `MINIERP_CONNECTION_STRING` and optional `MINIERP_DB_SERVER_TYPE`
   (default `Sqlite`). For SQLite use `Data Source=/absolute/path/mini-erp.db3`.
2. The saved connection in `mini-erp-sample.db3.connections.json` in the
   profile's application folder. Protect this file as a secret.
3. An existing `mini-erp-sample.db3` in the same folder.

Without a connection, the home page reports **Database setup required**.
A configured missing database waits for confirmation unless complete
bootstrap settings are available and the provider supports creation.
An empty account table gives **Administrator setup required**.
Once accounts exist the page reports **Ready**. An existing user's lost
access requires account recovery.

For unattended installation supply a connection and all three settings
through the host environment. Remove them after the first successful startup.

- `MINIERP_BOOTSTRAP_USER_NAME` (up to 64 characters)
- `MINIERP_BOOTSTRAP_FULL_NAME` (up to 96 characters)
- `MINIERP_BOOTSTRAP_PASSWORD`

The first God account and optional sample records share one transaction.
A failed sample load rolls back both and allows a retry. Existing accounts
prevent bootstrap and sample installation on subsequent starts.

`MINIERP_LOAD_SAMPLE_DATA` defaults to false. The IntelliJ Development
configuration explicitly enables it. Use that configuration only with demo
databases. Keep installation local over direct loopback HTTPS without a proxy.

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

The host registers the built-in Tripous operations. For example, use
`DataModule.SelectList` with `ModuleName` set to `SalesOrder`.
The session cleanup worker runs hourly after its first one-hour delay.
It deletes revoked and expired sessions in batches of 100 using one UTC
cutoff per run. It waits for database preparation and stops between batches.

## Application operations

Send these names in `OperationName` to `POST /api/operations`. Place the arguments in `Params`.

| Operation | Parameters and behavior |
|---|---|
| `Document.Calculate` | Send `ModuleName` and the working `DataModule` packet. Returns a recalculated `DataModule` without saving. |
| `Document.Post` | Send `ModuleName` and the saved draft's `Id`. Returns `Id` and the final `Code`. |
| `Document.Transform` | Send `ModuleName`, `Id` and `TargetModuleName`. Returns a new, unsaved `DataModule` packet. |
| `SelectView.Execute` | Send `ViewName` and optional `Filters`. Returns one named table in `Tables`. |
| `Dashboard.Load` | Send an empty `Params` object. Returns seven dashboard tables in `Tables`. |
| `App.GetDesktopRegistry` | Send an empty `Params` object to load the desktop session definitions and preferences. |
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

`App.GetDesktopRegistry` returns the following properties for the authenticated account.

- `Registry` contains the permitted forms and modules in catalog order, plus distinct lookups and locators referenced at any depth in the detail tree. Pass its JSON to `DesktopSessionRegistry.loadJson()`.
- `Commands` and `SelectViews` contain the definitions the user can access. The server filters each collection independently.
- `OpenDashboard` reflects the user's `Ui.OpenDashboardOnStartup` setting. `UserLevel`, `CultureCode` and `CanAdminister` describe the current account.

The registry and select views omit SQL text, server class names and initial filter values. The Web API has no JavaFX dependency.

### Documents

For a field change, include `TableName`, `FieldName` and the affected row's `RowKey` in the calculation request. Omit all three to recalculate the entire draft. Commit changes with `DataModule.Commit` before posting. Posting always reloads the document from the database.

A transformation checks access to both modules and applies the source document's business rules. To save the returned draft, pass it to `DataModule.Commit` using the target module name.

| Source module | Target modules |
|---|---|
| `SalesOrder` | `SalesDeliveryNote` |
| `SalesDeliveryNote` | `SalesInvoice`, `SalesReturn` |
| `SalesInvoice` | `CustomerReceipt`, `SalesCreditNote`, `SalesCancellation` |
| `PurchaseOrder` | `PurchaseDeliveryNote` |
| `PurchaseDeliveryNote` | `PurchaseInvoice`, `PurchaseReturn` |
| `PurchaseInvoice` | `SupplierPayment`, `PurchaseCreditNote`, `PurchaseCancellation` |
| `CustomerReceipt` | `CustomerReceiptCancellation` |
| `SupplierPayment` | `SupplierPaymentCancellation` |
| `StockTrade` | `StockTrade` (reversal) |

### Read models

`SelectView.Execute` checks the current user's access to the named view on each request. Omit `Filters` to run the registered query without filter values. For the default operators, supply a dictionary of text values in `Params`.

```json
{"ViewName":"SalesByMonth","Filters":{"FromDate":"2026-04-01","CurrencyCode":"EUR"}}
```

For explicit operators, supply an array of filter objects.

```json
{"ViewName":"SalesByCustomer","Filters":[{"Name":"TotalAmount","ConditionOp":"LessOrEqual","Value":1900}]}
```

`Dashboard.Load` returns `InvoiceTotals`, `StockValue`, `FinanceBalances`, `TopCustomers`, `TopSuppliers`, `StockSnapshot` and `Metrics` in that order. Both operations return `JsonDataTable` packets with column definitions even when a query returns no rows.

## Data protection

The host registers a persistent provider for `MiniErp.WebApi`. When the database is ready at startup, the host preloads the key ring and creates a Tink key if needed. If preloading fails, the host logs a warning and retries on first use. During initial installation, the first protection operation loads the keys after database setup. Certificate configuration errors still stop startup.

Keys expire 90 days after creation. The first operation in the final two days prepares a successor. Hosts refresh the cached ring on first use after 24 hours or at the next preparation or activation boundary, whichever comes first. The successor becomes primary when its predecessor expires. If the application was idle throughout the preparation period, the next operation after expiry creates and activates a key immediately. Earlier keys remain available to read existing tokens. All hosts using the same database must use the same key protection settings. Upgrade hosts together before the first early rotation. Older versions reject keys created less than 90 days apart.

Before first use, set `MINIERP_KEY_CERTIFICATE_PATH` to an absolute filesystem path to a dedicated PKCS12 file containing one RSA private key (at least 2048 bits) and its certificate. Supply `MINIERP_KEY_CERTIFICATE_PASSWORD` through secret configuration. Use a separate certificate for HTTPS. Back up the key file and its credentials separately from the database.

Without a key certificate, the sample stores **unencrypted keys** in the database. Use certificate protection in production. Changing storage mode or replacing the key pair requires a separate migration. A missing or mismatched certificate cannot unlock existing encrypted keys. Renew the certificate before expiry with the same key pair. The Java XML entries in `DataProtectionKey` are specific to Tink.
