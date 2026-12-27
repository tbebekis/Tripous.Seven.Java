# MiniCrm.WebApi

The Spring Boot host runs on JDK 25 with embedded Tomcat. Spring dependencies stay in this module. The server uses Tripous logging, MiniCrm.Lib and Tripous.RemoteOps without JavaFX.

## Local development

Run these commands from the repository root. The setup script uses Bash, OpenSSL and the JDK keytool. Run it once per development account.

```bash
Samples/MiniCrm/MiniCrm.WebApi/setup-dev-https.sh
mvn -pl :minicrm-webapi -am install
mvn -pl :minicrm-webapi spring-boot:run -Dspring-boot.run.profiles=development
```

In IntelliJ, reload Maven and select **Mini CRM Web API - Development**. The configuration builds the local dependencies before launching the server. Development binds to loopback at `https://localhost:8443/`. Stop the server before launching a second instance on the same port.

The script creates owner-only files in `~/.config/tripous/minicrm-java-tls/`.

- `server.p12` and `server.properties` belong to the server. Keep both private.
- `client.p12` holds just the trusted localhost certificate. The Java client reads its password from `client.pass`.
- `localhost.pem` is the public certificate for command-line checks.

The certificate covers localhost and 127.0.0.1 for 365 days. The script refuses to overwrite an existing directory. To renew it, move the directory aside, rerun setup and restart the local server and clients. The script leaves browser, system and JDK trust settings unchanged. A browser may warn about the self-signed certificate.

## Database and first run

The server uses the MiniCrm.Lib schema and account services. Supply Spring configuration externally. The following environment variables are supported.

| Variable | Purpose |
| --- | --- |
| `MINICRM_CONNECTION_STRING` | Tripous connection string, required in production. For local SQLite use `Data Source=/absolute/path/mini-crm.db3`. |
| `MINICRM_DB_SERVER_TYPE` | Sqlite (default), PostgreSql, MySql, Firebird, MsSql or Oracle. |
| `MINICRM_LOAD_SAMPLE_DATA` | Seed the CRM demo records and CUSTOMER number series. Defaults to false. The IntelliJ Development configuration enables it for demo databases. |
| `MINICRM_BOOTSTRAP_USER_NAME` | Initial production administrator login. |
| `MINICRM_BOOTSTRAP_FULL_NAME` | Initial production administrator display name. |
| `MINICRM_BOOTSTRAP_PASSWORD` | Initial production administrator password. |

Use the IntelliJ sample configuration only with demo databases. For your own data, leave sample loading disabled and provision the CUSTOMER number series separately.

Development prefers the explicit connection, then the saved connection in `mini-crm.db3.connections.json`, then an existing `mini-crm.db3`. These files live under the Web API development application directory, normally `~/.config/Tripous.MiniCrm.Java.WebApi.Development/` on Linux. Protect the connection file as a secret. The host can start without a database and waits for confirmation before creating a missing database. Only a local HTTPS client in Development is eligible for interactive setup. The HTTP setup routes are planned for the endpoints step.

Production requires an explicit connection and applies schema updates before accepting requests. If the account table is empty, provide all three bootstrap values through a secret store. Startup fails if any is missing or blank. After the first God account is created, remove those values. Existing accounts are left unchanged.

## Verification

With the development server running, use either check from the repository root.

```bash
java Tests/MiniCrm.WebApi/HttpsTest.java
curl --cacert "$HOME/.config/tripous/minicrm-java-tls/localhost.pem" -i https://localhost:8443/health/ready
```

The Java check opens the home page and verifies the readiness response with the client truststore. GET /health/ready returns 204 when the HTTPS host is up. It does not check database readiness. The home page reports Ready once the database has accounts. Until the database is prepared, requests under /api outside the /api/startup subtree receive HTTP 503. Responses use Cache-Control no-store. Authentication and operation endpoints are outside this initial host.

## Production

The executable JAR defaults to the production profile. Supply `MINICRM_TLS_KEYSTORE` as a file URI for a PKCS12 keystore with a private key and certificate chain for the service hostname. Provide `MINICRM_TLS_PASSWORD` through the deployment's secret management. Keep production credentials and keys outside the repository. Never deploy the development certificate. Set `SERVER_PORT` to override 8443.

```bash
java --enable-native-access=ALL-UNNAMED -jar Samples/MiniCrm/MiniCrm.WebApi/target/minicrm-webapi-0.1.0-SNAPSHOT.jar
```

Use a single profile. The host requires HTTPS at Tomcat and ignores forwarded headers. Both profiles use the same artifact.

## Logging

Spring and Tomcat report to the console. Tripous writes application events to timestamped files ending in `MiniCrm.WebApi.log` in the application's Logs directory. On Linux this defaults to `~/.config/Tripous.MiniCrm.Java.WebApi.Development/Logs` for development and `~/.config/Tripous.MiniCrm.Java.WebApi/Logs` for production, subject to XDG_CONFIG_HOME. No database log listener is registered.
