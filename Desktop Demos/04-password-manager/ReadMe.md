# Password Manager

Use disposable data only. This stage contains the SQLite schema, registry, vault services and data module. The JavaFX shell and confirmation dialogs follow in the next stage.

## How it works

- [RegistryVersion1](src/main/java/passwordmanager/data/RegistryVersion1.java) defines categories, the credential lookup, list filters and settings. The list excludes Password and Notes.
- [VaultService](src/main/java/passwordmanager/services/VaultService.java) creates the salt, verifier and iteration count together in DbIni. A new vault defaults to 100,000 PBKDF2-HMAC-SHA256 iterations. Unlock uses the stored count. The demo accepts counts from 1 to 10,000,000 and rejects malformed or incomplete settings. Lock clears the session key.
- [CredentialDataModule](src/main/java/passwordmanager/data/CredentialDataModule.java) encrypts Password and Notes with AES-GCM during the SQL post and restores the editor values on success or rollback. The SQLite file and other columns remain readable. A literal `v1:` in user input has no special meaning.
- [CredentialTransferService](src/main/java/passwordmanager/services/CredentialTransferService.java) writes `credential-export.json` in the application folder. The JSON string contains an authenticated AES-GCM snapshot of all rows, including metadata. The associated data is `PasswordManager.Export.v1`. Treat the whole file as sensitive. The export contains no master password or vault settings and cannot recover a lost vault.

Import replaces all categories and credentials. The caller must obtain confirmation first. The service validates the authenticated data and checks the encrypted fields before replacement in one transaction. Unsigned files and files from another vault are rejected, even when both vaults use the same password.

## Verify

Run the isolated tests from the repository root with JDK 25 and Maven.

```bash
mvn -Pjavafx-integration -pl :tripous-desktop-tests -am test -Dtest=PasswordManagerDemoTest -Dsurefire.failIfNoSpecifiedTests=false
```
