package pup.app.mimir.desktop

import pup.app.mimir.domain.*

/** The plain-language text each tool screen shows: what the tool is for, and what its output folder does. */
internal class ToolGuide(val headline: String, val detail: String, val outputHelp: String = "Leave this empty to save new files next to the originals.")

internal fun DesktopTool.guide(): ToolGuide = when (this) {
    DesktopTool.Organizer -> ToolGuide("Bring multi-disc games together",
        "Finds games that come on several discs (Disc 1, Disc 2…) and prepares a playlist, so your frontend lists them as one game.")
    DesktopTool.Archive -> ToolGuide("Shrink cartridge ROMs",
        "Puts each ROM in its own ZIP or 7z file. Great for NES, SNES, Game Boy and other cartridge systems.")
    DesktopTool.Chd -> ToolGuide("Compress disc images to CHD",
        "Turns CUE/BIN, ISO and GDI images into one smaller CHD file per game, with nothing lost. Works for PlayStation, Saturn, Dreamcast, PS2 and more. Disc images inside a ZIP or 7z are unpacked for you (the archive is not changed).")
    DesktopTool.ChdExtract -> ToolGuide("Turn CHD files back into disc images",
        "Checks each CHD, then extracts it to CUE/BIN (CDs) or ISO (DVDs) in a new folder named after the file. Nothing is overwritten and the CHD is kept. Dreamcast GD-ROM and hard-disk CHDs aren't supported yet.",
        "Leave this empty to extract next to each CHD, into a folder named after it.")
    DesktopTool.ChdMerge -> ToolGuide("Merge CUE/BIN tracks into one file",
        "Some CUE sheets come with one BIN file per track. This joins them into a single BIN and rewrites the CUE to match, which many frontends and tools prefer. The data is checked after joining, your originals are kept, and CUE sheets that already use one file are skipped.",
        "Leave this empty to save each merged game next to its CUE sheet, in a folder named after it.")
    DesktopTool.ChdUpgrade -> ToolGuide("Upgrade old CHD files",
        "Rewrites CHD files made by old versions of CHDMan (version 1 to 4) in the current version 5 format, which newer emulators expect. Files that are already version 5 are skipped, and the original is kept.",
        "Leave this empty to save the upgraded files into a \"CHD v5\" folder next to the originals.")
    DesktopTool.Rvz -> ToolGuide("Shrink GameCube and Wii games",
        "Converts disc images to Dolphin's RVZ format, which is much smaller and plays the same. An ISO inside a ZIP or 7z is unpacked for you.")
    DesktopTool.RvzRestore -> ToolGuide("Turn RVZ files back into ISOs",
        "Restores GameCube and Wii RVZ files to full ISO images, for tools that don't read RVZ. The RVZ files are kept unless you choose to delete them.",
        "Leave this empty to save each ISO next to its RVZ.")
    DesktopTool.Zcci -> ToolGuide("Compress 3DS cartridge images",
        "Converts decrypted Nintendo 3DS cartridge images to the smaller ZCCI format.")
    DesktopTool.Nsz -> ToolGuide("Compress Switch games",
        "Turns NSP packages into smaller NSZ files, and XCI cartridge images into XCZ. Needs your prod.keys.")
    DesktopTool.Nsp -> ToolGuide("Decompress Switch games",
        "Turns NSZ files back into standard NSP packages, and XCZ files back into XCI, for devices and tools that don't read the compressed formats.")
    DesktopTool.Verify -> ToolGuide("Check Switch packages",
        "Reads each NSP or NSZ and confirms it is complete and not corrupted. Nothing is written or changed.",
        "Verify only reads files, so there is no output.")
    DesktopTool.Extract -> ToolGuide("Unpack a Switch package",
        "Extracts an NSP or NSZ into a new folder named after the file. Existing folders are never overwritten.",
        "Leave this empty to unpack next to the package, into a folder named after it.")
    DesktopTool.Create -> ToolGuide("Build an NSP from a folder",
        "Packs the files in a folder (NCAs, tickets, certificates) into a single NSP.",
        "Leave this empty to save the NSP next to the folder.")
    DesktopTool.Xiso -> ToolGuide("Trim Xbox disc images",
        "Removes the extra padding from Redump images and keeps the game data.",
        "Leave this empty to save into an XISO folder next to the originals.")
    DesktopTool.Patch -> ToolGuide("Patch a ROM",
        "Applies an IPS, UPS or BPS patch to a ROM (plain or zipped) and saves the patched copy. The original is untouched.")
}

/** Ready-made NSZ settings. Anything else the user sets by hand shows up as "Custom". */
internal enum class NszPreset(val label: String, val mode: String, val level: Int, val description: String) {
    Fast("Fast", "block", 3, "Quickest, with the least shrinking. Works on every emulator that reads NSZ."),
    Balanced("Balanced", "block", 10, "A good middle: noticeably smaller than Fast and still quick."),
    Standard("Standard", "block", 18, "Mimir's usual setting: small files that emulators like Eden can read directly."),
    Smallest("Smallest", "solid", 22, "The smallest files, but slow to make. Solid files are not random access, so some emulators can't read them (Eden needs block files)."),
    Custom("Custom", "", 0, "Your own mode and level, set under More options.");
}

internal fun NszOptions.preset(): NszPreset = NszPreset.entries.firstOrNull { it != NszPreset.Custom && it.mode == mode && it.level == level } ?: NszPreset.Custom
