# MiniCrm.RemApp

The JavaFX client connects to [MiniCrm.WebApi](../MiniCrm.WebApi/ReadMe.md) over HTTPS. After authentication, the client loads the desktop registry and commands for the current account. A failed registry load triggers logout before the startup window closes.

## IntelliJ

Follow the Web API instructions to create the development certificate, then reload the Maven project. Select **Mini CRM Remote** to start the development server and client together. If the API is already running, select **Mini CRM RemApp - Development**. Use **Mini CRM RemApp - Release** for an API with a certificate trusted by the JDK.

Accept the initial address `https://localhost:8443/` or enter the HTTPS root of another server. Each attempt waits up to ten seconds for readiness and startup information. The address dialog allows a retry. The login dialog offers **Change Server**.

On the API host, confirm the database settings or choose a database when prompted. The server creates the schema. If setup fails, dismiss the error to check the server status again. If setup is still required, you can retry or cancel without restarting the client. The SQLite path belongs to the API host. The first administrator signs in immediately after account creation. Later runs use the normal login dialog.

## Profiles

The development build uses the trust store in `~/.config/tripous/minicrm-java-tls/client.p12` and its sibling `client.pass` only for `https://localhost:8443/` and `https://127.0.0.1:8443/`. Other addresses use the JDK trust settings.

Optional development sign-in requires `MINICRM_AUTO_SIGN_IN=true`, `MINICRM_BOOTSTRAP_USER_NAME` and `MINICRM_BOOTSTRAP_PASSWORD` in the client environment. It applies only to the two development addresses. Missing or rejected credentials leave the login dialog available. Keep secrets outside shared run configurations. The release build excludes the development login source and uses the standard JDK trust settings for every address.

The client remembers the confirmed server in `connection.json` and the selected login language in `LoginCulture.txt`. The configuration folders are `Tripous.MiniCrm.Java.RemApp.Development` and `Tripous.MiniCrm.Java.RemApp`. Tokens stay in memory. Normal window close allows up to three seconds for logout.

## Terminal

Build from the repository root with `mvn -pl :minicrm-remapp -am install`. With the API running, launch the development client with `mvn -Pdevelopment -pl :minicrm-remapp compile javafx:run`. Omit `-Pdevelopment` for the release client.

## Workspace

The toolbar and sidebar use the commands available to the signed-in user. Opening an existing form selects its tab. New forms load their lookups asynchronously and use the same session definitions for reference dialogs. The API handles reads, edits and FactBox requests.

Administrators can view connection metadata and toggle SQL logging on the server. The client requests SQL statements after the server confirms the change.

## Application settings

The client loads the signed-in user’s theme before opening the workspace. The toolbar saves a theme selection to the API and restores the previous choice if the server rejects it. **Application Settings** edits the scopes supplied by the server, sends only changed values and reloads the effective settings after saving.

**Web API Address** saves a local preference for the next sign-in. Editing the address leaves the current session connected to its original server.

## Accounts

Open the users form as an administrator. Choose **Home → Create User** on the list page to create a standard account. Edit a profile and use **Home → Change Password** to reset its password. The API revokes all sessions of the selected account on reset.

For your own account, choose **Change Password** in the sidebar. Enter the current password and confirm the new one. The API keeps this session open and revokes your other sessions. Passwords preserve leading and trailing spaces.

## Translations

At sign-in the client loads the effective dictionary for the selected language. Resource keys are case-insensitive. The client clears the dictionary when the session ends.

Administrators can open **String Resources** to edit a translation inline or in the multiline editor. English source text is read-only. **Delete Resource** removes the key in all languages.

After a successful save or delete the client reloads the dictionary for subsequent lookups. If the reload fails, the grid retains the committed change and the previous dictionary stays active. A separate notice suggests signing in again. If the write itself fails, the editor keeps the draft or the grid keeps the original row.
