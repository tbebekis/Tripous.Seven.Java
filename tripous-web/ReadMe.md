# Tripous Web

`tripous-web` is a Java 25 library for Spring MVC hosts. The Java module `tripous.web` requires `tripous.remoteops` transitively. Spring MVC and the JTE runtime are provided by the host. The library has no application entry point or JavaFX dependency.

## MVC views

Import `WebViewAttributes` in the host's Spring configuration to make `contextPath` available in MVC models. Its value is empty for a root deployment and `/minicrm` for an application mounted at that path. Prefix application URLs with this value once. A template served under `/minicrm/` can then resolve the script at `/minicrm/_content/TripousJS/js/tp.js`.

The [test host](../Tests/tripous-web-tests/) owns Spring Boot MVC, the JTE starter and the `io.github.tbebekis:tripous-js` resource JAR. The JTE Maven plugin generates Java sources from [home.jte](../Tests/tripous-web-tests/src/main/jte/home.jte) before compilation. Spring uses the compiled template at runtime. The host supplies a Tripous `StartupInfo` model without opening a database.

## Verify and run

From the repository root, run

```bash
mvn -pl :tripous-web-tests -am clean verify
java -jar Tests/tripous-web-tests/target/tripous-web-tests-0.1.0-SNAPSHOT.jar --server.port=8080 --server.servlet.context-path=/minicrm
```

Open [the test page](http://127.0.0.1:8080/minicrm/) and choose **Show TripousJS version**. The dialog displays the version loaded by the browser. Stop the host with Ctrl+C. Omit the context path option to serve the page at the root.

The automated tests use random loopback ports for both deployments. They check the rendered model, escaping of request text, stylesheet and script links, and the bytes of all 44 TripousJS resources. They also check that the source template and missing resources are unavailable over HTTP.
