# MiniCrm.RemClient

[WebApiClient](src/main/java/minicrm/remclient/WebApiClient.java) handles one in-memory session with [MiniCrm.WebApi](../MiniCrm.WebApi/ReadMe.md). Build from the repository root with `mvn -pl :minicrm-remclient -am install`.

The host supplies an HTTPS service root such as `https://localhost:8443/` and a JDK HTTP client with redirects disabled. The host configures certificate trust and closes the HTTP client. Use a separate WebApiClient for each session.

1. Call `waitUntilReadyAsync()` and `getStartupInfo(false)`. When the server permits local setup, use `setUpDatabase()` and `createFirstAccountAsync()`. Creating the first account also signs it in.
2. For an existing account call `signInAsync()`, optionally specifying the session culture. A rejected login returns false.
3. Pass a RemoteRequest with a fresh GUID to `executeAsync()`. Check IsSuccess and ErrorText in the returned map. HTTP failures complete the stage exceptionally. An optional SQL callback runs on the request thread.
4. Call `signOutAsync()` before closing the transport. Local credentials are cleared even if the logout request fails.

Calls run on virtual threads. Cancel the returned stage through `toCompletableFuture().cancel(true)` to interrupt a pending wait. A failed refresh requires a new sign-in because the server may have consumed the old refresh token.

Run `mvn -pl :minicrm-webapi -am test` to exercise the client against the embedded HTTPS server with a temporary certificate and SQLite database.
