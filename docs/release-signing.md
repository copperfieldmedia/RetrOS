# Local release signing

Test-record filenames below refer to the development checkout.

`prepare-release-signing.ps1` creates the local RetrOS release identity. `build-release.ps1` verifies that identity, builds a signed APK, runs release unit tests/lint by default, and verifies its certificate and 16 KiB ZIP alignment. These scripts neither publish nor install the APK. The existing development debug keystore and debug signing configuration remain unchanged.

Use Windows PowerShell 7 and a JDK (the Android Studio JBR is the default). From the project root:

```powershell
./scripts/prepare-release-signing.ps1
./scripts/prepare-release-signing.ps1 -VerifyOnly
# Run after other Gradle work has finished.
./scripts/build-release.ps1
```

The key uses RSA-3072, SHA256withRSA, PKCS12 and alias `retros-release`, with a 10,000-day certificate validity. It is stored under ignored `artifacts/private/signing/`:

| File | Purpose |
| --- | --- |
| `retros-release.p12` | Password-protected private key and certificate |
| `password.dpapi` | Random 256-bit password protected by Windows DPAPI CurrentUser |
| `certificate.der` | Public certificate, safe to fingerprint independently |
| `signing-metadata.json` | Public identity metadata, certificate hash and backup status |

The new private directory permits access to the current Windows user and SYSTEM. The script refuses to overwrite an existing or partial key set. Verification decrypts the password in memory, checks that the alias is a private-key entry and compares the exported certificate with recorded metadata. It does not print the password. `keytool` receives the password through its `-storepass:env`/`-keypass:env` interface, never through a command-line password argument. The temporary `RETROS_SIGNING_KEY_PASSWORD` variable is removed in `finally`.

The build script supplies only process-local `RETROS_RELEASE_STORE`, `RETROS_RELEASE_PASSWORD` and `RETROS_RELEASE_ALIAS`. Gradle configures release signing only when all three exist; partial values fail with a message that contains no values. Missing values leave ordinary debug development available and direct release builds unsigned. Use the release script when a verified signed candidate is needed.

The release script disables Gradle configuration caching, build caching and persistent daemons for its signing invocation. It clears all three release variables and clears mutable password buffers in `finally`, including on build failure. Java/.NET immutable strings and child process memory are necessarily used while signing; clearing variables is not a claim that a privileged debugger cannot observe those processes. Do not enable verbose environment logging, shell tracing, Gradle scans or a custom task that prints signing properties. No password is written to source, local properties, chat, a command argument or the verification report.

The full build runs `assembleRelease testReleaseUnitTest lintRelease`, verifies the APK signer and alignment, then publishes the single installer at `artifacts/release/RetrOS.apk`. The SHA-256 and certificate are recorded in `artifacts/release/release-verification.json`. Gradle also keeps its build output at `app/build/outputs/apk/release/app-release.apk`. The project enables release unit tests explicitly with `android.onlyEnableUnitTestForTheTestedBuildType=false`. The `-SkipChecks` diagnostic mode leaves the published installer in place. In-place updates require the existing installation to have the same release signer. Use a disposable device or a different application ID when evaluating a debug build alongside the release.

## Preserve the signing identity

The private signing directory is excluded from Git, corresponding-source archives, Android backups and shared build artifacts. A **portable encrypted backup and local recovery proof were verified on 21 November 2026**. Off-PC custody is still unverified: two private directories on this computer are not an offline disaster-recovery copy. The creation-time `backupStatus` in the original signing metadata is retained unchanged; the separate recovery reports below record the newer evidence.

DPAPI CurrentUser protection is tied to the Windows user profile and its protection keys. Copying `password.dpapi` and the keystore alone does **not** establish recovery after losing/recreating that account. The portable route decrypts the original password only while creating an age-encrypted bundle; recovery needs the bundle and its independent recovery identity, without DPAPI or the original signing directory. No key or password is printed, passed in an argument, committed or uploaded.

### Portable encrypted backup and proof

The new helpers use [age's standard recipient encryption](https://github.com/FiloSottile/age) and the JDK's PKCS12/signature implementation. They do not implement encryption primitives. `prepare-age.ps1` pins the official Windows amd64 **1.3.2** archive to SHA-256 `f48d8f8f9ebe903ab5027ed067652f2cc1db94bc206976430133b905dcd8e8c7`, published by the [official release API](https://api.github.com/repos/FiloSottile/age/releases/tags/v1.3.2). It checks the archive and installed executable bytes before use, retains the licence and records provenance under ignored `local-tools/age-v1.3.2`. This verifies the pinned HTTPS release digest; an independent Sigsum proof verification is not claimed.

```powershell
./scripts/prepare-age.ps1
# Optional disposable-key rehearsal; never reads the real release key.
./scripts/test-signing-backup.ps1
# Create once. Existing complete or partial recovery material is never overwritten.
./scripts/backup-release-signing.ps1
# Subsequent independent recovery checks do not read the original signing directory.
./scripts/backup-release-signing.ps1 -Mode Verify
```

The default private outputs are deliberately separate, owner/SYSTEM-only directories:

- `artifacts/private/signing-portable-backup/retros-signing-recovery.age` — authenticated encrypted bundle.
- `artifacts/private/signing-recovery-identity/retros-signing-recovery.key` — **secret recovery identity** that decrypts that bundle.

Creation and verification check the actual files' owner and all explicit/inherited allow rules as well as their parent directories. Inherited restrictive permissions are accepted; an explicit file rule granting another identity access is rejected. The disposable rehearsal tests both backup-file and identity-file broad-ACL rejection without changing real signing or recovery material.

Creation reads the existing PKCS12, password, public certificate and metadata into a bounded memory buffer, encrypts it through age, and clears mutable buffers. It checks that all four original files remain byte-identical. No plaintext keystore or password export file is created. Partial failures retain recovery material rather than silently replacing a potentially useful identity. No original signing file is rewritten.

`SigningRecoveryProbe.java` runs separately, accepts only a decrypted bounded stream on standard input, loads PKCS12 in memory, checks the exact public certificate, and signs/verifies a fresh random challenge. It rejects a changed challenge. It takes no signing-directory or DPAPI input and never writes the recovered keystore/password. The wrapper also rejects a wrong recovery identity, incorrect expected certificate, truncated ciphertext and tampered ciphertext. Process memory remains accessible to sufficiently privileged local tools; buffer clearing is not a claim of secure erasure of operating-system memory or SSD history.

The local proof passed with certificate `02f78b16e0d5b6249711780664328b4a0489e1358d46446e1df29aa1c78128da`, including a separate Verify invocation supplied an absent original directory. Evidence is creation/unchanged originals (`signing-portable-recovery-created.json`), independent recovery and negative checks (`signing-portable-recovery.json`), and disposable rehearsal (`signing-portable-fixture-test.json`). These reports contain public fingerprints and booleans, not secrets. This is a local cryptographic recovery proof, not a claim that a second physical machine has been tested.

**User handoff remains:** copy the encrypted `.age` file to storage outside this PC, and preserve the secret `.key` in a separate secure location, such as a trusted password manager or separately protected offline medium. Keep the recovery identity away from a publicly shared source/APK folder. Confirm both copies are retrievable before treating the signing identity as protected against loss of this PC. Nothing was uploaded or copied to external storage by these helpers.

On another system, use a trusted age installation and JDK 21+, decrypt the bundle to the probe's binary standard input, and supply the public alias and expected certificate hash. Avoid text-mode shell pipelines on Windows; the wrapper uses binary streams. The plaintext framing is eight ASCII bytes `RTSKB001`, then four big-endian 32-bit lengths and byte sequences: PKCS12 (1 MiB maximum), printable-ASCII password (1 KiB), certificate DER (16 KiB), original metadata JSON (16 KiB), followed by EOF. No paths are embedded or extracted. A different distributor may supply its own public fingerprint with `-ExpectedCertificate`; it must retain its own matching recovery identity.

Losing the signing key or access to its password can prevent updates to installations signed with that identity. Do not generate a replacement key under the same release name and assume Android will accept it. Store-specific upload-key/app-signing arrangements require a separate explicit publishing setup; none is configured by these scripts.

## Bind the release to its source

After successful checks and all source edits have settled:

```powershell
python scripts/collect-runtime-sources.py
python scripts/package-corresponding-source.py create --apk app/build/outputs/apk/release/app-release.apk
python scripts/package-corresponding-source.py verify artifacts/source-compliance/retros-corresponding-source.zip --check-workspace --apk app/build/outputs/apk/release/app-release.apk
```

The source package includes the signing workflow, not the distributor's key or DPAPI blob. Recipients can generate their own key and rebuild/relink modified source. The archive's APK hash binds a candidate; retain trustworthy build evidence and verify the APK contents before release. Source delivery, fresh-install recovery testing, compatibility/performance gates and actual publication remain separate from signing. See `source-distribution.md` for GPL/LGPL/MPL delivery requirements.

Primary references: [Android app signing](https://developer.android.com/studio/publish/app-signing), [Microsoft DPAPI protection scope](https://learn.microsoft.com/en-us/dotnet/api/system.security.cryptography.dataprotectionscope), and [JDK keytool password modifiers](https://docs.oracle.com/en/java/javase/21/docs/specs/man/keytool.html).
