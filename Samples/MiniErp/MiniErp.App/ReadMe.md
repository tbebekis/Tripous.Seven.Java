# MiniErp.App

MiniErp.App is the direct JavaFX host for Mini ERP. The current startup stage displays the signed-in user after authentication.

## First run

Use JDK 25 and Maven. Build the application and its dependencies from the repository root with `mvn -pl :minierp-app -am package`. The default build uses the application folder `Tripous.MiniErp.Java`.

Choose an existing database or accept the suggested SQLite file `mini-erp.db3`. The application saves the connection after both schemas are ready. Create the first administrator, then sign in with that account on later launches. The sample records remain optional.

Set `TRIPOUS_MINI_ERP_JAVA_CONNECTION` to a SQLite file path to override the default Java connection. Use a separate database from the C# sample.

## Development

For an isolated development database, build with `mvn -Pdevelopment -pl :minierp-app -am package`. Build the application and MiniErp.Lib together so both use the same profile. The development build uses `Tripous.MiniErp.Java.Development`, includes detailed startup diagnostics and writes its JAR under `target/development`. Maven skips installation and deployment of this JAR.

With the development setting `UseUsers` at its default of `false`, the application can sign in the only active user or the active account named by `TRIPOUS_MINI_ERP_DEBUG_USER` without prompting for credentials. Set `UseUsers` to `true` to require credentials. Use the development build only with isolated test data.
