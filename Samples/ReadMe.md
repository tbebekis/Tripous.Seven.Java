# Samples

Start with the [Desktop Demos](../Desktop%20Demos/ReadMe.md) for individual Tripous features. The samples combine those features in business applications.

1. [Mini CRM](MiniCrm/ReadMe.md) covers customers, contacts and activities.
2. Mini ERP includes [shared business contracts](MiniErp/MiniErp.Common/ReadMe.md) and the [database schema](MiniErp/MiniErp.Lib/ReadMe.md). The local and remote hosts share [JavaFX layouts](MiniErp/MiniErp.Desktop.Common/ReadMe.md). The [Mini ERP Web API](MiniErp/MiniErp.WebApi/ReadMe.md) provides the HTTPS host.

## Desktop demo mode

MiniCrm.App and MiniErp.App read `desktop-demo.json` beside the jpackage launcher or, when launched directly from a JAR, beside the application JAR. Use a separate distribution folder for each demo. Only the JSON Boolean `true` enables demo mode.

```json
{
  "DesktopDemo": {
    "Enabled": true
  }
}
```

Each demo uses a private SQLite database in the current user's configuration folder. Saved connections, connection environment overrides and automatic development sign-in are ignored.

| Application | Folder | Database |
| --- | --- | --- |
| Mini CRM | `Tripous.MiniCrm.Java.Demo` | `mini-crm.db3` |
| Mini ERP | `Tripous.MiniErp.Java.Demo` | `mini-erp.db3` |

The first launch prepares sample records and a local administrator. Sign in with `admin` and the initial demo password `tripous`. Change it under **General → Change Password**. Restarting preserves the new password. Use only sample data in these distributions.

Mini ERP installs missing sample versions before sign-in. If installation was interrupted after account creation, the next launch uses an active God account to resume it. Removing the marker restores the ordinary startup flow and leaves the demo database in place.

### Linux x64 distributions

Set `JAVA_HOME` to a Linux x64 JDK 25 with jlink and jpackage. Run the scripts from the repository root with Maven and Git on the path. Pass a release number in `YY.MM.DD.N` format and optionally a publish root.

```bash
Scripts/publish-minicrm-desktop.sh 26.12.29.1
Scripts/publish-minierp-desktop.sh 26.12.29.1
```

Each script runs a clean Maven release build of the application and its dependencies. Run them sequentially because the applications share Maven targets. The default destination is `../../Tripous.Seven.Java.Publish/<version>/desktop/<app>/linux-x64/` relative to the repository. Existing releases are preserved.

Run `sha256sum -c SHA256SUMS` in the output directory to verify the archive and manifest. Distribute the entire `.tar.gz` file. The adjacent unpacked image is ready for local testing. Launch `MiniCrm.App/bin/MiniCrm.App` or `MiniErp.App/bin/MiniErp.App` on a graphical Linux desktop. Each image includes its own Java runtime, JavaFX and SQLite.

### Windows x64 distributions with VirtualBox

On Linux, set `JAVA_HOME` to JDK 25. From the repository root, prepare a new folder in a writable VirtualBox shared drive. This step uses Git, curl, zip, unzip and an internet connection. It takes the application sources from the current commit and fetches a portable Windows JDK, Maven and the dependencies in a dedicated repository.

```bash
Scripts/prepare-windows-desktop.sh 26.12.29.1 /data/VMSF/TripousJava/26.12.29.1
```

Open the kit in Windows Explorer and double-click `BuildDesktopDemos.cmd`. Windows PowerShell runs the build offline in a temporary local folder. The kit contains `BuildDesktopDemos.log` after launch. A successful build writes the ZIP, manifest and checksums to `output/<app>/win-x64/`. Move an existing output folder before retrying.

Extract each ZIP into a local Windows folder before running `MiniCrm.App.exe` or `MiniErp.App.exe`. Check login and sample records on first launch and after restarting. Keep the release files outside the repository.

## Shared libraries

- [Shared](Shared) builds `samples-shared`. Its only direct dependency is `tripous-data`. Each sample registers `SessionSchema.registerSessionTables(version)` once in its application schema for all hosts. Use Mini CRM version 1 and Mini ERP version 2.
- [SharedWeb](SharedWeb) builds `samples-shared-web`. It depends on `samples-shared` and contains the web hosts' first-account, local installation, API status and data protection helpers. The web hosts supply Spring MVC. Desktop applications do not depend on this module.

## Data protection

`DataProtectionProvider.createEphemeral("MiniCrm.WebApi")` creates a fresh in-memory key for isolated use. Create separate protectors with `MiniCrm.Access.v1` and `MiniCrm.Refresh.v1`. Google Tink authenticates the application name and purpose with each AES-256-GCM ciphertext. Tokens use unpadded Base64 URL encoding. An ephemeral provider cannot recover tokens from a previous instance. Web hosts use a shared [database key repository](MiniCrm/MiniCrm.WebApi/ReadMe.md#data-protection) instead. The Web API registers the session service lazily so initial installation can run without a database.

## API sessions

`ApiSessions.login()` writes the session in the same transaction as the account login. `createSession()` accepts an already authenticated profile. Both return a `TokenResponse` with `AccessToken`, `RefreshToken` and `ExpiresIn` (seconds). Keep both credentials out of logs.

Access lasts up to 15 minutes within a fixed eight-hour session. `authenticate()` checks the current account and session in the database on each request. It returns the verified token and a fresh user context, or null for rejected credentials. `revoke()` ends that session.

Call `refresh()` once per refresh token and replace both credentials together. Serialize refresh requests per session. Replaying a spent refresh token revokes the entire session, including tokens issued by a concurrent successful refresh.
