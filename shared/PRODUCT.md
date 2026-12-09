# Mimir Desktop

## Users and purpose

Retro handheld and desktop emulation users preparing ROM libraries on local drives, SD cards, and mounted storage. Mimir consolidates repetitive library maintenance into a standalone local toolkit.

## First release

Multi-disc organisation, ZIP/7z archiving, CHD, Dolphin RVZ, Azahar ZCCI, both NSZ/NSP directions, Xbox XISO, and IPS/UPS/BPS patching. Windows x64, macOS Intel/Apple Silicon, and Linux x64. Steam Deck Desktop Mode uses desktop input.

## Product commitments

Preview and confirm file changes. Keep originals by default. Verify outputs before optional source deletion. Preserve frontend-compatible naming rules. Offer one serial queue, cancellation, durable reports, and space-saving totals. No telemetry, device transfers, emulator launching, or persistent library catalogue. No accounts or cloud dependency, with two deliberate exceptions the user must switch on themselves:

- **RetroAchievements lookup:** an opt-in check that sends ROM hashes to RetroAchievements using the user's own API key, kept in private storage. Everything else works offline.
- **Hash cache:** a small cache of file hashes (keyed by path, size and modified time) so unchanged files are not re-read. It is rebuilt from the files at any time and is not a catalogue of the user's games. The library screen scans live.

## Implementation boundaries

Kotlin/Compose Desktop is the main Mimir codebase. Its domain logic, job queue and screens are being shared with the Android app in stages (see the roadmap, phase 0), and the Android app stays shippable until the shared version matches it. Reuse tested Kotlin domain logic with provenance. Bundle runtime dependencies per target. Release requires signed Windows installers, signed/notarized macOS packages, source/license artifacts, and installed conversion checks on each target.
