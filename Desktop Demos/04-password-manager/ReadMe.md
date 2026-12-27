# Password Manager

Use a disposable master password and fake credentials only. This JavaFX demo shows how to protect selected fields of a generated data entry form.

## Run

Load the root Maven project in IntelliJ IDEA with JDK 25 and select **Password Manager**. To launch from the repository root in a terminal, run the following commands.

```bash
mvn -pl :password-manager -am install -DskipTests
mvn -pl :password-manager javafx:run
```

On first launch, acknowledge both SQLite messages and create a master password with at least eight characters, including uppercase, lowercase and a digit. **File → Application Folder** opens the data folder. On Linux the default is `~/.config/Tripous.PasswordManager.Java`. The demo stores `password-manager.db3` and `DbConnections.json` there.

## Try it

1. Open **Credentials**, enter a fake password and notes, select a category and save. **Generate Password** displays a generated value and replaces the system clipboard contents. The clipboard remains available after locking.
2. Save your changes before choosing **Lock**. Lock closes the workspace and discards unsaved edits. Try an incorrect password, then unlock the vault and reopen the saved entry. Cancelling either password dialog exits the application.
3. Choose **Export**, change a disposable record and use **Import** to restore the snapshot. Confirmation replaces both tables and closes their tabs. Cancellation and failed imports leave open forms intact.
4. Use **Application Settings** to control whether the credential list opens automatically. The theme and application settings use the System scope.

## How it works

- [AppHostStartup](src/main/java/passwordmanager/apphost/AppHostStartup.java) keeps the startup stage available as the owner of the master password dialogs. It hides that stage only after showing the new main window. Each unlock creates fresh pagers and forms.
- [RegistryVersion1](src/main/java/passwordmanager/data/RegistryVersion1.java) defines categories, the credential lookup, list filters and settings. The list excludes Password and Notes.
- [VaultService](src/main/java/passwordmanager/services/VaultService.java) creates the salt, verifier and iteration count together in DbIni. A new vault defaults to 100,000 PBKDF2-HMAC-SHA256 iterations. Unlock uses the stored count. The demo accepts counts from 1 to 10,000,000 and rejects malformed or incomplete settings. Lock clears the session key.
- [CredentialDataModule](src/main/java/passwordmanager/data/CredentialDataModule.java) encrypts Password and Notes with AES-GCM during the SQL post and restores the editor values on success or rollback. The SQLite file and other columns remain readable. A literal `v1:` in user input has no special meaning.
- [CredentialTransferService](src/main/java/passwordmanager/services/CredentialTransferService.java) writes `credential-export.json` in the application folder. The JSON string contains an authenticated AES-GCM snapshot of all rows, including metadata. The associated data is `PasswordManager.Export.v1`. Treat the whole file as sensitive. The export contains no master password or vault settings and cannot recover a lost vault.

After confirmation, the service validates the authenticated data and checks the encrypted fields before replacement in one transaction. Unsigned files and files from another vault are rejected, even when both vaults use the same password.

## Verify

Run the isolated tests from the repository root with JDK 25 and Maven.

```bash
mvn -Pjavafx-integration -pl :tripous-desktop-tests -am test -Dtest=PasswordManagerDemoTest,PasswordManagerUiTest -Dsurefire.failIfNoSpecifiedTests=false
```
