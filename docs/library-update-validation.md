# Library update validation

The update is integrated on `update/library-integration`; each feature has its own branch and commits.
Shared domain changes are committed on corresponding branches in the `shared` submodule.

| Feature | Branch |
| --- | --- |
| Portrait conversion actions (#32) | `fix/portrait-actions` |
| XCI ↔ XCZ (#30) | `feature/switch-xcz` |
| PS4 shortcuts (#31) | `feature/ps4-shortcuts` |
| Conversion storage checks | `feature/conversion-storage-checks` |
| Home and Switch navigation | `feature/unified-navigation` |
| DAT ROM organisation | `feature/dat-rom-organiser` |
| Duplicate detection and cleanup | `feature/duplicate-detector` |
| Fingerprint cache | `feature/library-scan-cache` |
| Integration regressions and test build | `test/update-validation` |

## Automated checks

```sh
./gradlew :core:test :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug
```

- 107 shared-core tests: passed.
- 16 Android JVM unit tests: passed.
- Android lint: passed (existing non-fatal warnings remain).
- Debug app and instrumentation APK builds: passed.

The device suite ran on an AYN Thor (ARM64): **13 tests passed**.

```sh
adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk
adb -s <serial> install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s <serial> shell am instrument -w pup.app.mimir.debug.test/androidx.test.runner.AndroidJUnitRunner
```

Device coverage:

- XML DAT parsing on Android, including offline external-DTD handling.
- Rename and sort through the real Storage Access Framework APIs.
- Relative M3U references and CRLF preservation.
- Renaming tracks when the CUE already has its canonical name.
- ZIP/raw duplicate detection and explicit duplicate deletion.
- Ordered ZIP disc contents matched against a raw CUE/track set.
- Shared-track preservation and complete copies in a review folder.
- Cache reuse and invalidation after a source changes.
- All 16,036 bundled PS4 CSV records parsed successfully.
- Synthetic CHD DVD and RVZ round trips through the bundled native backends and deep scanner.
- Synthetic XCZ container round trip, cancellation, invalid input and threaded-block ordering.
- Actual production footer constrained to 360 dp at 1.3× font scale: Convert remains within bounds
  and responds to touch. This tests the narrow layout on the landscape-native Thor without relying
  on the device rotating its physical display.

The SAF provider, narrow-layout activity and synthetic Python fixtures exist only in debug sources.
Test data is isolated in app-private cache and removed after the file-operation tests.

## Artifact and limits

`app/build/outputs/apk/debug/app-debug.apk` installs as **Mimir Test** (`pup.app.mimir.debug`),
alongside the existing release app. Device output is saved in `app/build/reports/device-tests.txt`.

Synthetic Switch fixtures contain no encrypted game NCAs or console keys. A real encrypted-game
acceptance run with user-owned keys/content remains separate from these deterministic tests.
No-Intro downloads use the source website and local import when terms acceptance/browser interaction
is required. Direct Redump downloads depend on source availability, with local import as fallback.
Storage providers that do not expose volume capacity cannot receive a destination-space precheck.
