# MiniErp.WebApi

This JDK 25 Spring Boot application hosts Mini ERP over HTTPS on port 8543.
The home page reports the installation state. `GET /health/ready` returns
204 when the server is listening. Ordinary API requests return 503 until
installation completes. Only the home page and readiness route are available
at this stage. The interactive setup endpoints and login follow separately.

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
