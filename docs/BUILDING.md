# Building Mimir Desktop

## Application

Use JDK 17. On Windows use `gradlew.bat` in place of `./gradlew`.

```sh
./gradlew test :desktop:classes
./gradlew :desktop:run
```

The first run downloads Gradle, Kotlin, Compose, and Maven dependencies. Tests use disposable directories and synthetic ROM data. Set `MIMIR_TEST_CHDMAN` to a CHDMan executable to enable the optional real DVD conversion test. Set `MIMIR_TEST_RUNTIME` to a complete runtime bundle to enable the synthetic GameCube and decrypted 3DS round-trip tests.

For restricted environments with already-cached compiler dependencies, `python3 scripts/verify-cached.py` compiles and tests core and desktop services directly. This fallback uses Kotlin 2.2.0 from the cache and excludes `Main.kt`; it is not a substitute for the Gradle build with the project's pinned Kotlin 2.2.20/Compose 1.9.1 configuration.

## Converter runtimes

Build on each target OS/architecture. JDK and converter binaries are architecture-specific; Java source sharing does not eliminate native builds.

Required build tools: Python 3.12+, Git, CMake, Ninja, a C/C++ toolchain, and MAME's SDL2 prerequisites. Linux needs the development libraries listed in `.github/workflows/backends.yml`. macOS uses Xcode command-line tools and Homebrew SDL2/pkg-config/dylibbundler. Windows uses MSYS2 MINGW64 with make, gcc, Python, CMake, Ninja, and SDL2.

```sh
python3 scripts/build-native.py
python3 scripts/collect-libraries.py build/native
python3 scripts/bundle-runtime.py
python3 scripts/check-runtime.py --smoke
```

`build-native.py` checks out pinned source revisions under ignored `runtime/sources`, applies the standalone Azahar CLI patch, builds all three executable backends, and emits corresponding-source archives. Use `--resume` to reuse a matching pinned checkout and incremental build; without it, modified checkouts are rejected. The desktop Azahar patch adds the required macOS frameworks. Dolphin disables frame dumping/controller integration and builds against its bundled libraries to avoid depending on Homebrew multimedia packages. `collect-libraries.py` collects non-system shared libraries and sets relative loader paths.

`bundle-runtime.py` downloads a pinned standalone Python distribution, checks its GitHub release asset SHA-256, installs pinned Python requirements, copies the worker and licenses, and writes SHA-256 hashes for runtime files. You can supply `--python-dir /path/to/relocatable/python` instead of downloading Python. A normal system Python installation is not a relocatable substitute.

Output layout:

```text
runtime/bundles/<windows-x64|macos-arm64|macos-x64|linux-x64>/
  bin/                  chdman, dolphin-tool, azahar-compress and libraries
  python/               standalone runtime and installed NSZ dependencies
  worker/nsz_worker.py
  licenses/
  manifest.json
```

Compose includes the matching platform directory in the installed app resources. The app-image task restores executable permissions, refreshes hashes after macOS native signing, and reseals the macOS app. Packaging validates the copied runtime and its worker before creating an installer. During development set `MIMIR_RUNTIME` to a different bundle directory if needed. Runtime availability is visible in Settings; hashes are checked before conversion. Python workers use `-I -B` so they do not load user site packages or write bytecode into the installed app. The worker loads only the explicitly imported key file, with no search through other key directories.

The `Build converter runtimes` GitHub workflow builds these target-specific artifacts and preserves executable permissions in tar files. The macOS ARM64 build has been exercised locally. Windows, Linux, and Intel Mac builds still need their matching CI runners before release.

## Signed release candidates

Prepare the matching runtime bundle and source archives first. No packaging command uploads a release.

```sh
python3 scripts/package-release.py
```

For unsigned local inspection use `--preview`. Stable candidates require:

- macOS: `MIMIR_MAC_IDENTITY` and `MIMIR_NOTARY_PROFILE`; import the Developer ID certificate into the build user's keychain and store notarization credentials with `xcrun notarytool store-credentials mimir` first. Set `MIMIR_NOTARY_PROFILE=mimir`. The credential command prompts securely; passwords are not passed by the packaging script.
- Windows: a code-signing certificate in the user's certificate store, `MIMIR_WINDOWS_CERT_SHA1`, `MIMIR_TIMESTAMP_URL`, and `signtool` on PATH. Install WiX 3 for MSI packaging.
- Linux: Debian packaging prerequisites, including `fakeroot`.

The version comes from `mimirVersion` in `gradle.properties`; Android and Desktop share it. The pinned Compose packager requires a positive major version on macOS, so the version must stay at 1.0.0 or higher.

The macOS script signs nested Mach-O files, regenerates runtime hashes after signing, seals the app, creates a DMG, submits it for notarization, and staples the accepted ticket. Do not additionally enable Gradle signing when using this script; it manages the signing order itself. Windows signs and verifies the MSI. Linux emits a DEB and an application tar archive for Steam Deck and other distributions.

Artifacts, checksums, notices, and source archives go to `build/release`. The release workflow then runs `scripts/combine-release.py`, which checks every platform's files and writes one `SHA256SUMS` for the whole release. Run the installed-app scenarios in VALIDATION.md before publication. Set `MIMIR_RELEASE_REPOSITORY` at runtime if the eventual release repository differs from `ItsRetroPup/Mimir`; an absent repository returns no available update.

Native AWT file dialogs are used for files and macOS folders. Windows/Linux folder selection uses Swing with the system look and feel because AWT has no directory-only dialog there.

## Data and recovery

App data locations:

- Windows: `%LOCALAPPDATA%/Mimir`
- macOS: `~/Library/Application Support/Mimir`
- Linux: `${XDG_DATA_HOME:-~/.local/share}/mimir`

`jobs.json` records job outcomes and statistics. Queued/running records become interrupted after restart; scan again before retrying. `keys/prod.keys` is imported locally with restrictive permissions where the filesystem supports them. Never attach keys to an issue report.

An `organiser-<id>.json` recovery journal lists completed actions and, if interrupted between journal writes, a `pending:` action. Inspect both source and destination before restoring moves; Mimir does not automatically replay interrupted filesystem changes.
