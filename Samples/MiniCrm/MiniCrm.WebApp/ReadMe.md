# MiniCrm.WebApp

This Spring Boot MVC host serves a precompiled JTE preview over HTTPS. The page loads the TripousJS resource JAR and uses a TripousJS button and information dialog. The preview does not open a database or provide sign-in or CRM operations.

## Build and test

Run from the repository root with JDK 25 and Maven.

```bash
mvn -pl :minicrm-webapp-tests -am clean verify
```

The build produces a regular JAR for the separate [test module](../../../Tests/MiniCrm.WebApp/) and an executable JAR with the `exec` classifier. The tests generate temporary certificates and check both profiles, resource URLs and restricted routes over HTTPS.

## Development

The application shares the [MiniCrm.WebApi localhost certificate](../MiniCrm.WebApi/ReadMe.md#local-development). If the development files are missing, run `Samples/MiniCrm/MiniCrm.WebApi/setup-dev-https.sh` once. The certificate is self-signed, so the browser may display a warning.

In IntelliJ IDEA, reload Maven and select **Mini CRM Web App - Development**. Alternatively, start the packaged application from the repository root.

```bash
java -jar Samples/MiniCrm/MiniCrm.WebApp/target/minicrm-webapp-0.1.0-SNAPSHOT-exec.jar --spring.profiles.active=development
```

Open [Mini CRM](https://localhost:8444/) and choose **About Mini CRM** to see the loaded TripousJS version. Development binds to loopback. Add `--server.servlet.context-path=/minicrm` to serve the page at [the nested URL](https://localhost:8444/minicrm/). Stop the host with Ctrl+C.

## Production profile

The default profile is `production`. Supply `MINICRM_WEBAPP_TLS_KEYSTORE` as a file URI for a PKCS12 server keystore and `MINICRM_WEBAPP_TLS_PASSWORD` through the deployment environment. Keep the keystore and password outside the repository. The default HTTPS port is 8444.
