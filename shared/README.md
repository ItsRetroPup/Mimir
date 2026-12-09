# Mimir Desktop

A local toolkit for preparing, organising, patching, and compressing retro game libraries on Windows, macOS, and Linux. Based on [Mimir for Android](https://github.com/ItsRetroPup/Mimir), by RetroPup.

## Included tools

| Tool | Input → output |
| --- | --- |
| Multi-disc Organizer | Multi-disc sets → ES-DE or generic M3U layouts |
| RomZipper | Cartridge ROM → ZIP or 7z |
| CHDMan | Supported CUE/GDI/ISO disc images → CHD |
| Dolphin RVZ | GameCube/Wii ISO → RVZ |
| Azahar ZCCI | Decrypted 3DS/CCI → ZCCI |
| NSP → NSZ | Switch NSP → block-compressed NSZ |
| NSZ → NSP | Switch NSZ → NSP |
| Xbox XISO | Redump Xbox ISO → trimmed XISO |
| ROM Patcher | Plain/zipped ROM + IPS/UPS/BPS → patched copy |

Select a tool and folder, scan, review source and destination paths, then confirm jobs for the shared queue. Originals are kept by default. Optional source deletion follows verification. Xbox outputs default to an `XISO` subfolder; source replacement in place is deliberately disabled. Patching always keeps its inputs.

The queue processes one job at a time, continues while you browse other tools, and records outcomes and space savings. Interrupted work never restarts automatically. Failed organiser rollback leaves a recovery journal in the app data folder.

## Development

Requirements: JDK 17, Python 3.12+ for build scripts, and network access for the first dependency resolution.

```sh
./gradlew test :desktop:run
```

The organiser, archive tools, Xbox converter, and patcher run without native converter bundles. Other tools show an availability message until their runtime bundle is prepared. Development mode uses `runtime/bundles/<platform>`; override with `MIMIR_RUNTIME` pointing to a bundle directory.

See [Building and packaging](docs/BUILDING.md), [verification status](docs/VALIDATION.md), and [upstream provenance](docs/PROVENANCE.md).

## Current status

A **macOS Apple Silicon preview** now builds and launches with the Java runtime, standalone Python, CHDMan, DolphinTool, and Azahar CLI bundled. The normal Gradle build passes. All 97 JVM tests and 8 Python tests pass, including bundled RVZ/ZCCI round trips, CHD verification, and Xbox conversion using synthetic fixtures.

The NSZ worker also passes a synthetic PFS0 round trip with a test-only key-loader mock. Encrypted game-package testing with privately supplied keys remains pending. **Windows, Linux, Intel Mac packages, visual UI review, and release signing/notarization still need validation.** Preview installers are unsigned and have not been published.

Switch conversions require your own `prod.keys`; Mimir never supplies keys or game content. Imported keys stay in private app storage and are excluded from worker diagnostics. ROM processing runs locally; update checks contact GitHub and can be disabled.

## Targets

Windows x64, macOS Intel and Apple Silicon, Linux x64. Steam Deck support targets Desktop Mode with mouse/keyboard controls. Distribution is through GitHub Releases; no accounts or cloud services are required.

MIT for Mimir code. Converter components retain their own licenses; see [third-party notices](THIRD_PARTY_NOTICES.md).
