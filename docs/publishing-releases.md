# Publish the Android and Windows downloads

Each public version has one Git tag and one GitHub Release. The README’s two download links follow the release marked **Latest**. Keep the asset filenames below so existing links continue to work. [GitHub release download links](https://docs.github.com/en/repositories/releasing-projects-on-github/linking-to-releases)

## Build and test

On Windows, start with the byte-preserving Git checkout described in the source guide. Its local Git rules prevent nested upstream settings from changing audited native files during checkout. [Windows source checkout](source-distribution.md#check-out-the-source-on-windows)

For a new companion version, update `Version` in `windows/RetrOS.Companion/RetrOS.Companion.csproj` before building. Setup reads this version from the published EXE. Keep the installer's existing `AppId` so Windows recognises an upgrade.

1. Use a clean checkout of the public repository on Windows, with PowerShell 7, Python 3.10 or newer, Git, the .NET 10 SDK and Inno Setup 6.7. The Android build also needs the project’s native toolchain and the maintainer’s existing release-signing credentials. Keep signing material outside the checkout. [Inno Setup](https://jrsoftware.org/isdl.php) · [Android build and corresponding source](source-distribution.md) · [Release signing](release-signing.md)
2. Run the Android release build and the Windows packaging script. The Windows script runs the offline companion tests, publishes a self-contained x64 app and builds the per-user installer. If the compiler is in a custom location, pass its path with `-Compiler`.

```powershell
.\scripts\build-release.ps1 -IncludeDeviceTests
.\scripts\build-windows-installer.ps1
```

3. In a Windows user profile with no existing RetrOS installation, run the lifecycle check. It verifies file hashes and the Start menu shortcut, reinstalls to the same location, launches the installed app, uninstalls it, and checks that user data survives. Install the signed APK on the Android test devices and exercise first-time setup and a transfer. An existing reviewed Windows publish can be packaged using `-PublishedDirectory`.

```powershell
.\scripts\test-windows-installer.ps1
```

4. Collect the source dependencies and package the source corresponding to this exact APK. The compressed ZIP includes the hash of the APK. Keep generated files under the ignored `artifacts` directory.

```powershell
python scripts/collect-runtime-sources.py
python scripts/package-corresponding-source.py create --compress --apk artifacts/release/RetrOS.apk
```

## Upload to GitHub Releases

1. Commit and review the public source. Sign in to the GitHub CLI with an account that can publish releases. Choose a fresh tag. The example uses the first public preview’s tag, which is already taken for future releases.

```powershell
gh auth login
git tag v0.3.0-preview.1
git push origin refs/tags/v0.3.0-preview.1
```

2. Write a short Markdown release note at `artifacts/release/notes.md`. Include both app versions, platform requirements, changes worth knowing about, and the matching source download. Run the publisher from the same clean checkout with the release tag pointing at its HEAD.

```powershell
python scripts/publish-release.py v0.3.0-preview.1 --title "RetrOS 0.3.0 preview 1" --notes artifacts/release/notes.md --apk artifacts/release/RetrOS.apk --installer artifacts/windows/RetrOS-Companion-Setup-x64.exe --source artifacts/source-compliance/retros-corresponding-source.zip
```

3. The publisher checks the remote tag, compares the archived source with the checkout and verifies its APK binding. It uploads the APK, installer, source ZIP and `SHA256SUMS.txt` to a draft. Once GitHub confirms the expected sizes and hashes, it publishes and marks the release **Latest**. Running the same command again resumes an interrupted draft. Use a new tag if any published file changes.
4. Push the reviewed branch to the repository and open both download buttons from the GitHub front page while signed out. Check the filenames and compare their SHA-256 values with the release checksums. Previous releases keep their matching files. [RetrOS releases](https://github.com/copperfieldmedia/RetrOS/releases)
