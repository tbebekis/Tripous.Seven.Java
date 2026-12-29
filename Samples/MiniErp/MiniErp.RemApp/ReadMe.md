# MiniErp.RemApp

The JavaFX desktop client connects to [MiniErp.WebApi](../MiniErp.WebApi/ReadMe.md) over HTTPS. The server owns the database and runs the business logic. The client loads the forms, commands and views available to the signed-in user.

## IntelliJ IDEA

Use JDK 25 for the project and Maven runner. For local development, follow the [Web API development instructions](../MiniErp.WebApi/ReadMe.md#development) to generate the localhost certificate and client trust store once. Reload the root Maven project.

| Run configuration | When to use it |
| --- | --- |
| **Mini ERP Remote** | Start the development API and client together. The API enables sample data for initial setup. |
| **Mini ERP RemApp - Development** | Connect to an already running development API. |
| **Mini ERP RemApp - Release** | Connect to an API whose certificate the JDK trusts. |

The combined configuration starts two processes. When finished, close the client to sign out and stop the Web API separately in IntelliJ.

## First connection

Accept `https://localhost:8543/` for the local development API or enter another HTTPS server address. If the API is still starting when the connection attempt times out, retry once the server is ready.

On the API host, confirm the suggested SQLite database or choose another connection when prompted. Database paths refer to the server. Create the first God account when requested. Subsequent sessions use the login dialog.

Use **Change Server** at login to try another server. The client updates `connection.json` only after the workspace opens. If sign-in or workspace loading fails, the previous address stays saved.

To set the address for the next launch while signed in, use **Application Settings → Web API Address**. This saves the address immediately and leaves the current session on its original server.

## Profiles

Development uses `~/.config/tripous/minierp-java-tls/client.p12` and the adjacent `client.pass` only for `https://localhost:8543/` and `https://127.0.0.1:8543/`. Other addresses use the JDK trust settings. Release uses the JDK trust settings for every address.

The two clients store their preferences separately under the user's configuration directory in `Tripous.MiniErp.Java.RemApp.Development` and `Tripous.MiniErp.Java.RemApp`.

## Terminal

With the API running, execute one of the following commands from the repository root using JDK 25.

Development client

```bash
mvn -pl :minierp-remapp -am package -DskipTests -Dminierp.remapp.run=true -Pdevelopment
```

Release client

```bash
mvn -pl :minierp-remapp -am package -DskipTests -Dminierp.remapp.run=true '-P!development'
```

Both commands build the required modules before launching JavaFX. The launch property isolates build output from concurrent Web API builds. To build the release client without launching it, use `mvn -pl :minierp-remapp -am package`.
