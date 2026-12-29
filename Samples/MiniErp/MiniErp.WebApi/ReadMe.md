# MiniErp.WebApi

This JDK 25 Spring Boot application hosts Mini ERP over HTTPS on port 8543.
The home page reports the installation state. `GET /health/ready` returns
204 when the server is listening. Database installation and remote operations
are pending. Ordinary API requests return 503 until installation completes.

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
