# MiniErp.App

MiniErp.App is the direct JavaFX host for Mini ERP. After authentication the main window shows the commands available to the signed-in user. Open a form from the command tree or select its command again to return to its existing tab.

Dashboard shows sales, purchases, inventory and finance summaries. Enable **Open Dashboard on Startup** in Application Settings to open it automatically for the current user. The Views group provides four filterable reports by customer, supplier or month.

## Run from IntelliJ IDEA

Open the root Maven project with JDK 25. Select **Mini ERP - Release** or **Mini ERP - Development** in the run configuration list and click Run. Each configuration builds the application and its dependencies together before launching JavaFX.

## First run

Use JDK 25 and Maven. Build the application and its dependencies from the repository root with `mvn -pl :minierp-app -am package`. The default build uses the application folder `Tripous.MiniErp.Java`.

Choose an existing database or accept the suggested SQLite file `mini-erp.db3`. The application saves the connection after both schemas are ready. Create the first administrator, then sign in with that account on later launches. After sign-in, Mini ERP lists any missing sample data versions. Choose **No** to continue and receive the offer again on the next launch. Choose **Yes** to install all pending versions in one transaction. After installation, acknowledge the message and restart the application. If installation fails, the changes are rolled back and the application stays open.

Set `TRIPOUS_MINI_ERP_JAVA_CONNECTION` to a SQLite file path to override the default Java connection. Use a separate database from the C# sample.

## Development

For an isolated development database, build with `mvn -Pdevelopment -pl :minierp-app -am package`. Build the application and MiniErp.Lib together so both use the same profile. The development build uses `Tripous.MiniErp.Java.Development`, includes detailed startup diagnostics and writes its JAR under `target/development`. Maven skips installation and deployment of this JAR.

With the development setting `UseUsers` at its default of `false`, the application can sign in the only active user or the active account named by `TRIPOUS_MINI_ERP_DEBUG_USER` without prompting for credentials. Set `UseUsers` to `true` to require credentials. Use the development build only with isolated test data.
