<p align="center">
<img width="256" height="256" alt="newlogo" src="https://github.com/user-attachments/assets/e2e9a687-f345-47ae-8829-ba7512e9a6bd" />
</p>

<img width="960" height="540" alt="Screenshot_20261028-171639" src="https://github.com/user-attachments/assets/1dc6feb7-c007-4b09-8ddb-88ce5bfcb0e1" />



# Mimir

Mimir is an open source toolkit for retro handheld owners, for **Android** and for **Windows, macOS and Linux**
(see [Mimir Desktop](#mimir-desktop)). It tidies, converts and shrinks your game library. File-changing workflows show you what will change before you confirm.

## Video Guide
<p align="center">
<img width="1280" height="720" alt="maxresdefault" src="https://github.com/user-attachments/assets/2dab615d-0e77-4dda-a9d4-b2bb54378b86" />

[Feature Showcase Video Here!](https://www.youtube.com/watch?v=EZ3KD1OhbNE)
</p>

## What Mimir does

- **ROM Organiser:** identify games with No-Intro or Redump XML DATs, preview canonical names,
  and optionally sort into ES-DE or generic system folders. Import DATs or ZIP packs, download
  available Redump DATs, or open No-Intro’s download page and import the result. Saved DATs work offline.
- **Multi-disc Organizer:** create frontend-ready `.m3u` playlists for games spanning multiple discs.
- **PS4 Shortcuts:** search 16,036 title IDs from [SerialStation](https://www.serialstation.com),
  including regional releases, or enter a missing title and CUSA ID to create a `.dpt` shortcut.
- **Vita Shortcuts:** search the built-in Vita title list and create `.psvita` or `.dpt` shortcuts.
- **Switch:** one section for NSP ↔ NSZ and XCI ↔ XCZ, sharing your imported `prod.keys`.
- **ES-DE Systems:** install community custom-system definitions and configure ROM folders.
- **ROM Patcher:** apply IPS, UPS or BPS patches to plain or zipped ROMs.
- **RomZipper, CHDMan, Dolphin RVZ, Azahar ZCCI and Xbox XISO:** archive, compress or trim
  supported games on the device.

**Stats** shows space savings and processed games. Home presents one tool collection without
separate Tools and Space savers categories. Conversion actions wrap on phone-width screens.

### Library scans and safety

Standard library scans hash raw ROMs, ZIP members and CUE/GDI track sets. Optional deep scans
reconstruct CHD v5 CD/DVD images or RVZ images in temporary internal storage, hash the reconstructed
content, then remove the workspace. Compressed library files are preserved. A format that cannot
be verified is shown as unsupported or unmatched and is left unchanged.

Verified fingerprints are cached when the storage provider reports reliable size and modification
metadata. **Full rescan** bypasses the cache. Organisation verifies copies before removing originals and updates affected CUE, GDI and
M3U references. Naming conflicts and ambiguous DAT matches are not selected for changes.

Conversions check internal temporary space and output space before the queue starts and before
each job, with additional checks after reading compressed Switch headers. Capacity estimates include
source staging, output growth and a reserve. Storage providers that do not expose capacity cannot
be checked in advance; write failures still preserve sources and remove partial conversion outputs.

[![Get it on Obtainium](https://raw.githubusercontent.com/ImranR98/Obtainium/main/assets/graphics/badge_obtainium.png)](https://apps.obtainium.imranr.dev/redirect.html?r=obtainium%3A%2F%2Fadd%2Fhttps%3A%2F%2Fgithub.com%2FItsRetroPup%2FMimir)

## RetroPup

I run the RetroPup YouTube channel, where you can subscribe for tips, tricks, and tutorials for retro handhelds.

[![Subscribe on YouTube](https://img.shields.io/badge/Subscribe-YouTube-FF0000?logo=youtube&logoColor=white)](https://youtube.com/@ItsRetroPup)

[![ko-fi](https://ko-fi.com/img/githubbutton_sm.svg)](https://ko-fi.com/Y8Y81SUTLJ)

## Current Modules

### ROM Organiser
Scans a user-selected ROM folder and detects multi-disc games using common naming patterns.

Current behaviour:
- previews intended changes before applying them
- requires confirmation before file operations
- skips conflicts instead of blocking non-conflicting operations
- moves the track files a `.cue` or `.gdi` names together with it, and leaves a game alone when a track is missing
- applies deterministic frontend-specific output rules

### Frontend Presets
Current preset support includes:
- ES-DE
- Other

Current preset behaviour:
- ES-DE groups multi-disc games into a per-game folder and generates an `.m3u`
- Other (the default) keeps discs in the platform folder and generates an `.m3u`

### RomZipper
Select ZIP (the default) or 7z before scanning your ROM folder. Review the results and select
which ROMs to archive. Mimir skips existing targets for the selected format and removes each
original ROM only after reading the archive back and finding the same ROM inside. The conversion report shows how many ROMs were archived,
the original and archive totals, and the size difference.

Current supported extensions:
- Nintendo handheld: `.gb`, `.gbc`, `.gba`, `.nds`
- Nintendo home console: `.nes`, `.fds`, `.fig`, `.sfc`, `.smc`, `.swc`
- Nintendo 64: `.n64`, `.v64`, `.z64`
- Atari: `.a26`, `.a52`, `.a78`, `.lnx`
- Sega home consoles: `.md`, `.gen`, `.smd`, `.32x`
- Sega 8-bit / portable: `.sms`, `.gg`, `.sg`, `.sc`
- NEC / other Japanese systems: `.pce`, `.sgx`, `.ws`, `.wsc`, `.ngp`, `.ngc`
- Computer / miscellaneous: `.col`, `.cv`, `.d64`, `.tap`, `.tzx`, `.z80`, `.sna`, `.rom`, `.mx1`, `.mx2`

Archive naming behaviour:
- strips the original file extension before creating the archive
- example: `Pokemon.gba` becomes `Pokemon.zip` or `Pokemon.7z`

### Converter Tools

Each converter lets you scan a folder, select files, review existing output conflicts, and track
progress. Existing outputs are deselected by default. You can select them to overwrite after
confirmation. The conversion report shows completed jobs, original and output sizes, and the size
difference. Converters offer a **Delete original files** option after successful conversion. Xbox
XISO always replaces the source image under the same name.

#### CHDMan

Supported system and source formats:
- Dreamcast: `.gdi`, `.cue`, `.iso`
- PlayStation 1: `.cue`, `.iso`
- PlayStation 2: `.iso`
- PlayStation 3: `.iso`
- Sega CD: `.cue`, `.iso`
- Sega Saturn: `.cue`, `.iso`
- PlayStation Portable: `.iso`

CHDMan scans all supported systems together. PSP and PS3 use DVD mode. When the selected
jobs include PS2 games, choose CD for NetherSX2 or DVD for ARMSX2 at confirmation. The remaining
systems use CD mode.
PS3 CHDs load in ARMSX3 1.0.6 and later; an encrypted image keeps using the `.dkey` beside it, which
Mimir leaves in place. CHDMan works on a copy in internal storage, so a conversion needs free space
there of about twice the image's size; Mimir checks this before starting.

Each scan includes compatible files in the selected folder plus matching system subfolders (see
[System folders](#system-folders)). `.bin` files are consumed through their `.cue` sheet and are not independent conversion targets.

Conversion progress reports completed images out of the selected total. Users can stop a scan or
conversion immediately, or finish the current conversion and stop before the next one. An optional
toggle deletes the successfully converted source image; for `.cue` and `.gdi` inputs it also deletes
the same-folder track files referenced by that descriptor.

Every new CHD is read back with `chdman verify`, and every new RVZ and ZCCI is compared with the
original game inside it. If a check fails, the new file is discarded, the original is kept and the
report says so. These checks make each conversion take longer.

Mimir bundles the Android ARM64 CHDMan executable at
`app/src/main/jniLibs/arm64-v8a/libchdman.so`, built from the official MAME source revision
`ecf0add29f06ba131994dca5b88c3a0edf6c2ad8`. The C++ runtime is linked statically so CHDMan can be launched directly from Mimir's native-library directory. Mimir detects a
missing executable and stops before changing files.

CHDMan is distributed under GPL-2.0-or-later. The included license is available in the app assets
at `licenses/MAME-GPL-2.0.txt`. Before publishing a release, publish the complete corresponding
MAME source for revision `ecf0add29f06ba131994dca5b88c3a0edf6c2ad8` (including the build instructions used for this binary) or a
valid GPLv2 source offer.

#### Native converter backends

Mimir bundles the following Android ARM64 command-line backends in
`app/src/main/jniLibs/arm64-v8a/`:

- DolphinTool: `.iso` to `.rvz`, using RVZ with 128 KiB blocks and Zstandard level 5.
  Expected binary: `libdolphintool.so` (GPL-2.0-or-later).
- Azahar: decrypted `.3ds` / `.cci` to `.zcci`, using `libazahar.so` built from Azahar
  `2126.0-alpha1` revision `e11f3da49346a45c400001ea424de298649618c8` (GPL-2.0-or-later).
  The reproducible standalone-target patch and build instructions are in
  `docs/azahar-compression-cli.patch` and `docs/azahar-compression-build.md`.

#### Xbox XISO

Mimir can trim original Xbox Redump `.iso` dumps to XISO for Hakux and xemu. Select a folder
containing `.iso` files directly or in an Xbox subfolder (see [System folders](#system-folders)). The scan only lists
images that still contain the Redump video partition (XGD1, XGD2, or XGD3); existing XISOs and
non-Xbox ISOs are left out.

The conversion rewrites the XDVDFS game partition with directories and files packed contiguously,
matching `extract-xiso -r`, and keeps the original file name. It is implemented in Kotlin and reads
the source in place, so no cache copy of the image is needed. Each XISO is written to a temporary
`.mimir-xiso` file beside its source; the original is deleted and the XISO renamed only after
every game file in the two has been compared. Make sure the storage has room for one extra XISO while converting.

#### NSZ to NSP

Mimir can decompress Nintendo Switch `.nsz` packages to `.nsp`. The converter uses the MIT-licensed
NSZ 5.0.0 Python package through the embedded Chaquopy Python runtime, with Android ARM64 builds of
`zstandard` and `pycryptodome`. Select a folder containing `.nsz` files directly or in a Switch subfolder
(see [System folders](#system-folders)), scan it, and choose the packages to convert. Mimir checks each
package with NSZ's verify first, so a damaged one is reported instead of converted. Source `.nsz` files are
kept unless you enable **Delete original files**. NSZ requires a user-provided `prod.keys` file; use the
**Import prod.keys** action on the NSZ to NSP page. Mimir copies the selected file into app-private
storage so it remains available after restarts and does not depend on the original document
location.

#### NSP to NSZ

Mimir can also compress Nintendo Switch `.nsp` packages to `.nsz`, using the same NSZ 5.0.0 package
and the same imported `prod.keys`. It uses NSZ's block compression (`nsz -B`: Zstandard level 18
in 1 MiB blocks) and drops update delta fragments, as NSZ does by default. Block NSZ files can be
read in place, so emulators such as Eden list and run them without installing them first. NSZ's
own block compressor uses child processes, which Android apps cannot start, so Mimir runs the same
algorithm on a thread pool; the files it writes are byte-for-byte what `nsz -B` writes. After compressing, Mimir runs
NSZ's quick verify, which decompresses the new file in memory and checks every NCA hash; a file that
fails is deleted and reported. Select a folder containing `.nsp` files directly or in a Switch subfolder
(see [System folders](#system-folders)). Source `.nsp` files are kept unless you enable **Delete original files**.
All four Switch conversions copy the input package to internal storage while they work. Allow free space
there of about twice the package's size.

All four Switch conversions run entirely on-device. Mimir does not bundle or download Nintendo keys or game
content. Only use it with keys and content you are legally entitled to use.
#### XCI and XCZ

The Switch section also offers **XCI to XCZ** and **XCZ to XCI**. Compression uses NSZ-compatible
block compression and verifies the result. As with upstream NSZ defaults, compression retains the
secure game partition and omits update/delta content. Decompression estimates expanded content size
from the NCZ section tables before conversion. Originals are retained unless explicitly selected
for deletion after a successful output write.

#### System folders

Converter scans read the selected folder and any subfolder named after the tool's system. Names are
matched loosely: case, spaces, dashes, underscores, dots and trailing tags such as `(Decrypted)` are
ignored, so `Nintendo 3DS`, `nintendo_3ds` and the No-Intro `Nintendo - Nintendo 3DS (Decrypted)`
all count. Selecting a system folder itself, such as `n3ds`, scans everything inside it.

- Azahar ZCCI: `3ds`, `n3ds`, `new 3ds`, `nintendo 3ds`, `new nintendo 3ds`
- Dolphin RVZ: `gamecube`, `gc`, `gcn`, `ngc`, `nintendo gamecube`, `wii`, `nintendo wii`
- NSZ to NSP and NSP to NSZ: `switch`, `nsw`, `nintendo switch`
- Xbox XISO: `xbox`, `ogxbox`, `original xbox`, `microsoft xbox`
- CHDMan Dreamcast: `dreamcast`, `dc`, `sega dreamcast`
- CHDMan PS1: `ps1`, `psx`, `psone`, `playstation`, `playstation 1`, `sony playstation`
- CHDMan PS2 / PS3: `ps2` / `ps3`, `playstation 2` / `playstation 3`, with an optional `sony` prefix
- CHDMan Sega CD: `sega cd`, `segacd`, `mega cd`, `megacd`, `sega mega cd`
- CHDMan Saturn: `saturn`, `sega saturn`
- CHDMan PSP: `psp`, `playstation portable`, `sony psp`

No-Intro and Redump folder names (`Nintendo - Wii`, `Sony - PlayStation`, `Microsoft - Xbox` and so on)
are recognised too.

### PS Vita Shortcuts
Mimir includes a built-in searchable PS Vita shortcut database.

Current behaviour:
- search by game title or app ID
- select an output directory on-device
- create shortcuts directly from search results
- choose either `.psvita` or `.dpt` shortcut files
- generate `.dpt` files with a `[vita_game_id]` section followed by the game ID
- detect existing shortcuts in the currently selected format
- allow mistaken additions to be removed immediately from the same screen

### PS4 Shortcuts

The bundled `ps4_titles.csv` catalogue was supplied by the project owner and sourced from
[SerialStation](https://www.serialstation.com). Search by title or CUSA ID; region labels distinguish
releases. Shortcut names include the CUSA ID to avoid collisions. Each DPT contains
`[ps4_game_id]CUSAxxxxx`. Existing shortcuts can be detected and removed after confirmation;
manual entry handles games missing from the catalogue.

### ES-DE Custom Systems
The ES-DE Systems tool downloads the latest Android custom-system definitions from
[GlazedBelmont/es-de-android-custom-systems](https://github.com/GlazedBelmont/es-de-android-custom-systems), scans the selected ROM root for ES-DE system folders, lets users relocate each detected system with a folder picker, and installs the resulting `es_systems.xml` and `es_find_rules.xml` under the selected ES-DE folder's `custom_systems` directory. Default entries retain `%ROMPATH%/<system-folder>`; relocated entries use absolute Android storage paths. Restart ES-DE after installation so it reloads the definitions.

### ROM Patcher
Pick a plain or zipped ROM and an `.ips`, `.ups` or `.bps` patch. Mimir names the result after the
patch (for example `Game (Hack).sfc`). You can save it beside the original ROM or choose a different
output folder. For ZIP input, Mimir patches the largest file in the archive and saves the result
in a new ZIP. UPS and BPS checksums are verified before writing, and the original ROM is kept.

### Stats
The Stats link on the home screen shows lifetime totals for the six space savers (RomZipper,
CHDMan, Dolphin RVZ, Azahar ZCCI, Xbox XISO and NSP to NSZ): space saved, games compressed, and a breakdown per
tool. Totals are kept on the device across restarts and updates. **Reset stats** clears the totals and
starts a new tracking period after confirmation.

## Requirements

Mimir supports Android 10 (API 29) and later on ARM64 devices. ROM library tools process files
on-device. ES-DE definition downloads and app update checks use the network.

## Updates

When Mimir opens it checks the latest [GitHub release](https://github.com/ItsRetroPup/Mimir/releases).
If it is newer, a dialog lists what's new with **Skip** (ask again next launch), **Skip this
version** and **Download**. The APK is checked against GitHub's SHA-256 when provided and against the installed
app's signing key. Android's installer then opens and asks once to allow installs from Mimir.
Debug builds don't check, since a release can't install over a debug-signed app.

## Mimir Desktop

Mimir Desktop is the same toolkit for a computer. It lives in `desktop/`, shares the `core/` module with the
Android app, and is built from this same repository.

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

Desktop also has library pages (Library, DAT check, Health check, Hash report, SD card names, File inspector).
It also has **Vita shortcuts** and **PS4 shortcuts**: search the built-in title lists (the same ones Android uses) and
save `.psvita` or `.dpt` shortcuts into the folder your frontend reads. Existing files are never overwritten.

Select a tool and folder, scan, review source and destination paths, then confirm jobs for the shared queue.
Originals are kept by default. Optional source deletion follows verification. Xbox outputs default to an
`XISO` subfolder; source replacement in place is deliberately disabled. Patching always keeps its inputs.
The queue processes one job at a time, continues while you browse other tools, and records outcomes and
space savings. Interrupted work never restarts automatically. A failed organiser rollback leaves a recovery
journal in the app data folder.

Switch conversions require your own `prod.keys`; Mimir never supplies keys or game content. Imported keys stay in
private app storage and are excluded from worker diagnostics. ROM processing runs locally; update checks contact
GitHub and can be disabled.

**Targets:** Windows x64, macOS Intel and Apple Silicon, Linux x64. Steam Deck support targets Desktop Mode with
mouse and keyboard. Distribution is through GitHub Releases (the same `vX.Y.Z` release as the Android APK; both apps share one version number); no accounts or cloud
services are required. Preview installers are unsigned, so macOS and Windows will warn about an unidentified
publisher. Windows, Linux and Intel Mac packages are still being validated. The Windows version does not include Dolphin RVZ yet (Dolphin needs a Visual Studio build there); the tool shows as unavailable.

**Running it from source:** needs JDK 17, Python 3.12+ for the build scripts, and network access the first time.

```sh
./gradlew :desktop:run
```

The organiser, archive tools, Xbox converter and patcher work without native converter bundles. Other tools show
an availability message until their runtime bundle is prepared. Development mode uses `runtime/bundles/<platform>`;
set `MIMIR_RUNTIME` to a bundle directory to override. See [Building and packaging](docs/BUILDING.md),
[verification status](docs/VALIDATION.md) and [upstream provenance](docs/PROVENANCE.md).

## Open Source

Mimir is an open source project, and suggestions are welcome. If there are tools or workflows you think would be useful for retro handheld owners, open an issue or suggest them through the project page.

GitHub:
https://github.com/ItsRetroPup/Mimir

## License

MIT. See [LICENSE](LICENSE). Converter components and libraries keep their own licenses; see
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

## Development test build

Run `./gradlew :core:test :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug`.
The debug APK installs as **Mimir Test** (`pup.app.mimir.debug`), alongside the release app.
Device tests use a debug-only DocumentsProvider and synthetic, non-game fixtures. The release APK
contains neither the fixture provider nor its test activity/Python module.
