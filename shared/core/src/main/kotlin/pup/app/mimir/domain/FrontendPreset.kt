package pup.app.mimir.domain

enum class FrontendLayout {
    FolderAsFile,
    PlaylistAtRootWithoutMoves,
    PlaylistAtRootWithDiscFolder,
}

enum class FrontendPreset(
    val displayName: String,
    val layout: FrontendLayout,
) {
    EsDe("ES-DE", FrontendLayout.FolderAsFile),
    Other("Other", FrontendLayout.PlaylistAtRootWithoutMoves),
    /** The playlist sits in the system folder and the discs move into a folder named after the game. */
    DiscFolder("Playlist and disc folder", FrontendLayout.PlaylistAtRootWithDiscFolder),
}
