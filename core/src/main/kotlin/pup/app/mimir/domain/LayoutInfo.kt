package pup.app.mimir.domain

/*
 * Words and example trees for each organiser layout. Shared so desktop and Android describe the layouts the same way.
 */

/** What each way of organising multi-disc games looks like, in words and as a small file tree. */
class LayoutInfo(val title: String, val worksWith: String, val effect: String, val tree: String)

private const val GAME = "Final Fantasy VII"
fun FrontendPreset.info(): LayoutInfo = when (this) {
    FrontendPreset.Other -> LayoutInfo("Playlist beside discs", "RetroArch, Batocera, Recalbox and most other frontends",
        "Nothing is moved. A playlist is added next to your discs.",
        "$GAME.m3u\n$GAME (Disc 1).chd\n$GAME (Disc 2).chd")
    FrontendPreset.DiscFolder -> LayoutInfo("Playlist and disc folder", "Batocera, Knulli, muOS, RetroArch",
        "Discs move into a folder named after the game. The playlist sits beside that folder.",
        "$GAME.m3u\n$GAME/\n  $GAME (Disc 1).chd\n  $GAME (Disc 2).chd")
    FrontendPreset.EsDe -> LayoutInfo("Folder as file", "ES-DE",
        "Discs and playlist move into one folder named like a playlist, so the frontend shows a single game.",
        "$GAME.m3u/\n  $GAME.m3u\n  $GAME (Disc 1).chd\n  $GAME (Disc 2).chd")
}

/** The layouts, in the order that goes from "least change" to "most tidy for one frontend". */
val layoutOrder = listOf(FrontendPreset.Other, FrontendPreset.DiscFolder, FrontendPreset.EsDe)

