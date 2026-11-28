<p align="center">
<img width="256" height="256" alt="newlogo" src="https://github.com/user-attachments/assets/e2e9a687-f345-47ae-8829-ba7512e9a6bd" />
</p>

<img width="960" height="540" alt="Screenshot_20261028-171639" src="https://github.com/user-attachments/assets/1dc6feb7-c007-4b09-8ddb-88ce5bfcb0e1" />



# Mimir

Mimir is an open source Android toolkit for retro handheld owners. It tidies, converts and shrinks
your game library right on the device. File-changing workflows show you what will change before you confirm.

## What Mimir does

**Tools**
- **Multi-disc Organizer:** finds games that span more than one disc and writes an `.m3u` playlist
  for each, so your frontend lists the game once and can swap discs.
- **Vita Shortcuts:** search the built-in PS Vita title list and save a `.psvita` or `.dpt` shortcut,
  so your frontend can list and launch games installed in Vita3K.
- **ES-DE Systems:** downloads the latest community custom systems for ES-DE on Android, points each
  one at its ROM folder, and installs them into ES-DE.
- **NSZ to NSP:** decompresses Switch `.nsz` files into full `.nsp` packages for emulators that can't
  read NSZ. Needs your own `prod.keys`.
- **ROM Patcher:** applies an IPS, UPS or BPS patch (a translation, romhack or bug fix) to a plain or zipped ROM
  and saves a patched copy in the destination folder you choose.

**Space savers**
- **RomZipper:** archives cartridge ROMs (Game Boy, GBA, DS, NES, SNES, N64, Genesis and more)
  as ZIP or 7z, with one ROM per archive.
- **CHDMan:** compresses PS1, PS2, PS3, PSP, Saturn, Dreamcast and Sega CD disc images into one
  lossless `.chd` per game.
- **Dolphin RVZ:** compresses GameCube and Wii `.iso` files to `.rvz`, Dolphin's lossless format.
- **Azahar ZCCI:** compresses decrypted 3DS games to `.zcci`, which Azahar plays directly.
- **Xbox XISO:** trims the unused video partition and padding from Redump Xbox `.iso` files for xemu
  and Hakux.
- **NSP to NSZ:** compresses Switch `.nsp` packages into `.nsz`, which Switch emulators install
  directly. Needs your own `prod.keys`.

**Stats** shows how much space the space savers have freed and how many games they've compressed.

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
original ROM after writing its archive. The conversion report shows how many ROMs were archived,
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
`.mimir-xiso` file beside its source; the original is deleted and the XISO renamed only after the
write succeeds. Make sure the storage has room for one extra XISO while converting.

#### NSZ to NSP

Mimir can decompress Nintendo Switch `.nsz` packages to `.nsp`. The converter uses the MIT-licensed
NSZ 5.0.0 Python package through the embedded Chaquopy Python runtime, with Android ARM64 builds of
`zstandard` and `pycryptodome`. Select a folder containing `.nsz` files directly or in a Switch subfolder
(see [System folders](#system-folders)), scan it, and choose the packages to convert. Source `.nsz` files are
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
Both Switch tools copy the input package to internal storage while they work. Allow free space
there of about twice the package's size.

Both Switch converters run entirely on-device. Mimir does not bundle or download Nintendo keys or game
content. Only use it with keys and content you are legally entitled to use.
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

## Open Source

Mimir is an open source project, and suggestions are welcome. If there are tools or workflows you think would be useful for retro handheld owners, open an issue or suggest them through the project page.

GitHub:
https://github.com/ItsRetroPup/Mimir

## License

MIT. See [LICENSE](LICENSE).
