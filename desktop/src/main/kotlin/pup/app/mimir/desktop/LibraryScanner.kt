package pup.app.mimir.desktop

import pup.app.mimir.domain.*
import java.nio.file.*
import java.nio.file.attribute.BasicFileAttributes
import java.io.RandomAccessFile

class LibraryScanner {
    fun scan(options: ScanOptions, token: StopToken = StopToken()): Preview {
        val root = SafeFiles.checked(options.root)
        require(Files.exists(root)) { "Choose an existing ROM folder or file." }
        if (options.tool == DesktopTool.Patch) return patchPreview(options, token)
        require(Files.isDirectory(root)) { "Choose a ROM folder." }
        if (options.tool == DesktopTool.Create) return createPreview(options, root)
        val paths = mutableListOf<Path>(); val notices = mutableListOf<String>()
        Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                token.check()
                if (dir.fileName.toString().startsWith(".mimir-")) return FileVisitResult.SKIP_SUBTREE
                return FileVisitResult.CONTINUE
            }
            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                token.check()
                if (attrs.isRegularFile && !file.fileName.toString().startsWith(".mimir-")) paths.add(file.toAbsolutePath().normalize())
                return FileVisitResult.CONTINUE
            }
            override fun visitFileFailed(file: Path, exc: java.io.IOException): FileVisitResult {
                notices += "Could not read $file: ${exc.message}"; return FileVisitResult.CONTINUE
            }
        })
        val entries = paths.map { RomEntry(root.relativize(it).toString().replace('\\', '/'), it.fileName.toString(), sizeBytes = Files.size(it)) }
        val descriptorCache = paths.filter { it.toString().substringAfterLast('.').lowercase() in setOf("cue", "gdi") }
            .associateWith { token.check(); runCatching { descriptorTracks(it) } }
        val trackReferences = descriptorCache.values.mapNotNull { it.getOrNull() }.flatten().groupingBy { it.toString().lowercase() }.eachCount()
        if (options.tool == DesktopTool.Organizer) {
            val plan = ChangePlanner.buildPlan(RomScanner.scan(entries), options.preset, options.replacePlaylists) { relative ->
                // Playlists are tiny; anything big is not one, so it is treated as unreadable (and left alone).
                runCatching { SafeFiles.inside(root, relative).takeIf { Files.size(it) <= 1_000_000 }?.let { Files.readString(it) } }.getOrNull()
            }
            val items = plan.changes.mapNotNull { change ->
                try {
                val actions = change.operations.map { op -> when (op) {
                    is FileOperation.CreateDirectory -> Action("mkdir", target = SafeFiles.inside(root, op.relativePath).toString())
                    is FileOperation.MoveFile -> Action("move", SafeFiles.inside(root, op.sourcePath).toString(), SafeFiles.inside(root, op.targetPath).toString())
                    is FileOperation.WriteTextFile -> Action("write", target = SafeFiles.inside(root, op.relativePath).toString(), text = op.contents)
                    is FileOperation.RetireFile -> Action("move", SafeFiles.inside(root, op.relativePath).toString(), SafeFiles.inside(root, op.backupPath).toString())
                    is FileOperation.DiscardFile -> Action("discard", target = SafeFiles.inside(root, op.relativePath).toString())
                    else -> error("Unsupported organiser operation")
                } }
                val sources = change.sourceFiles.map { SafeFiles.inside(root, it) }.toMutableSet()
                val extraMoves = mutableListOf<Action>()
                for (descriptor in sources.toList().filter { it in descriptorCache }) {
                    val tracks = descriptorCache.getValue(descriptor).getOrThrow()
                    val move = actions.firstOrNull { it.kind == "move" && it.source == descriptor.toString() }
                    if (move != null) {
                        for (track in tracks) {
                            require(descriptorCache.entries.none { (other, result) ->
                                other !in sources && result.getOrNull().orEmpty().any { it.toString().equals(track.toString(), true) }
                            }) { "Track ${track.fileName} is shared with a descriptor outside this game set." }
                            val target = Path.of(move.target).parent.resolve(track.fileName).toString()
                            val existingMove = (actions + extraMoves).firstOrNull { it.kind == "move" && it.source.equals(track.toString(), true) }
                            require(existingMove == null || existingMove.target.equals(target, true)) { "Conflicting track destination: $track" }
                            if (existingMove == null) extraMoves += Action("move", track.toString(), target)
                        }
                    }
                    sources.addAll(tracks)
                }
                val allActions = actions.filter { it.kind != "write" && it.kind != "discard" } + extraMoves + actions.filter { it.kind == "write" } + actions.filter { it.kind == "discard" }
                WorkItem(tool = options.tool, title = change.title, source = root.toString(), target = SafeFiles.inside(root, change.detailPath).toString(),
                    stamps = sources.associate { it.toString() to SafeFiles.stamp(it) }, actions = allActions)
                } catch (e: WorkStopped) { throw e } catch (e: Exception) { notices += "Skipped ${change.title}: ${e.message}"; null }
            }
            return Preview(items, notices + plan.conflicts, paths.size)
        }
        options.outputTemplate.let { template -> OutputTemplate.problem(template)?.let { throw IllegalArgumentException("Output path pattern: $it") } }
        val items = mutableListOf<WorkItem>(); val reserved = mutableSetOf<String>()
        val aliases = options.tool.converter?.folderAliases.orEmpty()
        for (path in paths.sortedBy { it.toString().lowercase() }) {
            token.check()
            if (options.only != null && path.toString() !in options.only) continue
            var ext = path.fileName.toString().substringAfterLast('.', "").lowercase()
            // Disc images inside a .zip or .7z: look inside, and treat the image we find as the input.
            var archiveEntry: String? = null; var unpackedBytes = 0L; var archiveHasOtherFiles = false
            if (options.tool in setOf(DesktopTool.Chd, DesktopTool.Rvz) && ArchiveInputs.isArchive(path.fileName.toString())) {
                val wanted = if (options.tool == DesktopTool.Chd) ChdSystem.entries.flatMap { it.supportedExtensions }.toSet() else options.tool.converter!!.sourceExtensions
                try {
                    val entries = ArchiveInputs.list(path)
                    val found = ArchiveInputs.primary(entries, wanted) ?: continue // an archive of something else: not ours, stay quiet
                    if (entries.any { it.size < 0 }) { notices += "Skipped ${path.fileName}: the archive does not record file sizes"; continue }
                    archiveEntry = found.name; ext = found.name.substringAfterLast('.', "").lowercase(); unpackedBytes = entries.sumOf { it.size }
                    archiveHasOtherFiles = !ArchiveInputs.holdsOnlyTheGame(entries, wanted)
                } catch (e: WorkStopped) { throw e } catch (e: Exception) { notices += "Skipped ${path.fileName}: ${e.message}"; continue }
            }
            val relative = root.relativize(path)
            val parentNames = listOf(root.fileName.toString()) + (0 until relative.nameCount - 1).map { relative.getName(it).toString() }
            val direct = path.parent == root
            val system = if (options.tool == DesktopTool.Chd) ChdSystem.entries.firstOrNull { s -> parentNames.any { SystemFolders.matches(it, s.folderAliases) } }
                ?: ChdPlanner.extensionsWithOneSystem[ext] ?: options.chdSystem else null
            val eligible = when (options.tool) {
                DesktopTool.Archive -> ext in RomZipperPlanner.supportedExtensions
                DesktopTool.Verify, DesktopTool.Extract -> ext in setOf("nsp", "nsz") // any folder depth is fine
                DesktopTool.ChdExtract, DesktopTool.ChdUpgrade -> ext == "chd"
                DesktopTool.ChdMerge -> ext == "cue"
                // Switch: packages and cartridge images, compressed (NSP/XCI) or not (NSZ/XCZ).
                DesktopTool.Nsz -> ext in setOf("nsp", "xci") && (direct || parentNames.any { SystemFolders.matches(it, aliases) })
                DesktopTool.Nsp -> ext in setOf("nsz", "xcz") && (direct || parentNames.any { SystemFolders.matches(it, aliases) })
                DesktopTool.RvzRestore -> ext == "rvz"
                DesktopTool.Chd -> ext in system!!.supportedExtensions && (direct || parentNames.any { SystemFolders.matches(it, system.folderAliases) })
                else -> ext in options.tool.converter!!.sourceExtensions && (direct || parentNames.any { SystemFolders.matches(it, aliases) })
            }
            if (!eligible) continue
            try {
                if (options.tool == DesktopTool.Xiso) {
                    val offset = RandomAccessFile(path.toFile(), "r").use { Xiso.findPartitionOffset(LocalImage(it), it.length()) }
                    if (offset == null || offset == 0L) continue
                }
                if (options.tool == DesktopTool.ChdMerge) {
                    // A sheet that already points at one file has nothing to merge, so it is left out quietly.
                    if (!CueMerger.needsMerge(TextFiles.decode(Files.readAllBytes(path)).lines())) continue
                }
                if (options.tool == DesktopTool.ChdUpgrade) {
                    val version = RandomAccessFile(path.toFile(), "r").use { ChdHeader.version(LocalImage(it), it.length()) }
                    if (version == null || version >= 5) continue // not a CHD, or already current
                }
                if (options.tool == DesktopTool.Zcci) {
                    val state = RandomAccessFile(path.toFile(), "r").use { ThreeDsRom.inspect(LocalImage(it), it.length()) }
                    require(state == ThreeDsRomState.Decrypted) { "${path.fileName}: $state. A decrypted 3DS cartridge image is required." }
                }
                val extension = when {
                    options.tool == DesktopTool.Archive -> options.format.extension
                    options.tool == DesktopTool.Nsz && ext == "xci" -> "xcz"
                    options.tool == DesktopTool.Nsp && ext == "xcz" -> "xci"
                    else -> options.tool.extension
                }
                val usesTemplate = options.outputTemplate.isNotBlank() && options.tool.usesOutputTemplate
                var target = if (usesTemplate) templateTarget(options, root, path, relative, extension)
                    else if (options.tool == DesktopTool.Verify) path  // nothing is written
                    else if (options.tool == DesktopTool.Extract || options.tool == DesktopTool.ChdExtract || options.tool == DesktopTool.ChdMerge) (options.output?.let { SafeFiles.checked(it.resolve(relative).parent ?: it) } ?: path.parent).resolve(path.fileName.toString().substringBeforeLast('.'))
                    else if (options.output != null) SafeFiles.checked(options.output.resolve(relative).resolveSibling("${path.fileName.toString().substringBeforeLast('.')}.$extension"))
                    else if (options.tool == DesktopTool.Xiso) path.parent.resolve("XISO").resolve(path.fileName)
                    else if (options.tool == DesktopTool.ChdUpgrade) path.parent.resolve("CHD v5").resolve(path.fileName)
                    else path.resolveSibling("${path.fileName.toString().substringBeforeLast('.')}.$extension")
                require(target != path || options.tool == DesktopTool.Verify) { "Choose a separate output folder for ${options.tool.title}; source replacement is not enabled." }
                val folderOutput = options.tool == DesktopTool.Extract || options.tool == DesktopTool.ChdExtract || options.tool == DesktopTool.ChdMerge
                if (options.tool != DesktopTool.Verify) {
                    val resolved = applyConflictPolicy(target, folderOutput, options.conflictPolicy, reserved)
                    if (resolved == null) { notices += "Skipped ${path.fileName}: ${if (folderOutput) "the folder" else "the output"} $target already exists"; continue }
                    target = resolved
                }
                if (!reserved.add(target.toString().lowercase())) { notices += "Skipped $path: duplicate output $target"; continue }
                val tracks = if (archiveEntry == null && ext in setOf("cue", "gdi")) descriptorCache.getValue(path).getOrThrow() else emptyList()
                val inputs = listOf(path) + tracks
                // Retaining tracks referenced by any other descriptor is conservative and safe.
                val shared = tracks.any { trackReferences.getValue(it.toString().lowercase()) > 1 } ||
                    descriptorCache.any { (descriptor, result) -> descriptor.parent == path.parent && result.isFailure }
                items += WorkItem(tool = options.tool, title = path.fileName.toString(), source = path.toString(), target = target.toString(),
                    stamps = inputs.associate { it.toString() to SafeFiles.stamp(it) }, tracks = tracks.map { it.toString() },
                    format = extension, nsz = options.nsz, discMode = system?.discType(options.ps2Mode)?.commandName ?: "createcd",
                    deleteSource = options.deleteSource && !shared && !archiveHasOtherFiles && options.tool != DesktopTool.ChdExtract && options.tool != DesktopTool.ChdMerge, targetStamp = if (options.tool != DesktopTool.Verify && Files.exists(target)) SafeFiles.stamp(target) else null,
                    warnings = when { !options.deleteSource -> emptyList(); shared -> listOf("Shared track files: originals will be kept."); archiveHasOtherFiles -> listOf("The archive holds other files too, so it will be kept."); else -> emptyList() },
                    archiveEntry = archiveEntry, unpackedBytes = unpackedBytes)
            } catch (e: WorkStopped) { throw e } catch (e: Exception) { notices += "Skipped ${path.fileName}: ${e.message}" }
        }
        return Preview(items, notices, paths.size)
    }
    /** Where a converted file goes when the person has set an output-path pattern. It can never leave the output (or scanned) folder. */
    private fun templateTarget(options: ScanOptions, root: Path, source: Path, relative: Path, extension: String): Path {
        val base = options.output?.let { SafeFiles.checked(it) } ?: root
        val folders = (0 until relative.nameCount - 1).map { relative.getName(it).toString() }
        val rendered = OutputTemplate.render(options.outputTemplate, source.fileName.toString().substringBeforeLast('.'), extension, source.parent?.fileName?.toString().orEmpty(), folders)
        return SafeFiles.inside(base, rendered)
    }
    /**
     * Decides what to do with an output that already exists, following the user's policy.
     * Returns the path to use, or null to skip this game. Folders can't be overwritten (a folder is
     * only ever created fresh), so for them Overwrite behaves like Skip. [reserved] holds names this
     * scan has already planned, so two games can't both pick "Game (2)".
     */
    private fun applyConflictPolicy(target: Path, folder: Boolean, policy: ConflictPolicy, reserved: Set<String>): Path? {
        val exists = Files.exists(target, LinkOption.NOFOLLOW_LINKS)
        if (!exists) return target
        return when {
            policy == ConflictPolicy.KeepBoth -> target.resolveSibling(ConflictPolicy.keepBothName(target.fileName.toString(), folder) { name ->
                val candidate = target.resolveSibling(name)
                Files.exists(candidate, LinkOption.NOFOLLOW_LINKS) || candidate.toString().lowercase() in reserved
            })
            folder || policy == ConflictPolicy.Skip -> null
            else -> target // Ask and Overwrite keep the existing output in the preview; the screen decides what is ticked
        }
    }
    /** One job: pack the plain files directly inside the chosen folder into `<folder name>.nsp`. */
    private fun createPreview(options: ScanOptions, root: Path): Preview {
        val files = Files.list(root).use { stream -> stream.filter { Files.isRegularFile(it, LinkOption.NOFOLLOW_LINKS) && !it.fileName.toString().startsWith(".") }.sorted().toList() }
        require(files.isNotEmpty()) { "This folder has no files to pack. Choose the folder that holds the NCA, ticket and certificate files." }
        require(files.size <= 256) { "Too many files (${files.size}) for one NSP." }
        require(files.map { it.fileName.toString().lowercase() }.toSet().size == files.size) { "Two files share a name that differs only by letter case." }
        val directory = options.output?.let { SafeFiles.checked(it) } ?: root.parent
        val wanted = SafeFiles.checked(directory.resolve("${root.fileName}.nsp"))
        require(wanted.parent != root) { "Choose an output folder outside the folder being packed." }
        val target = applyConflictPolicy(wanted, false, options.conflictPolicy, emptySet())
            ?: return Preview(emptyList(), listOf("Skipped ${wanted.fileName}: the output $wanted already exists"), files.size)
        return Preview(listOf(WorkItem(tool = DesktopTool.Create, title = "${root.fileName}.nsp", source = root.toString(), target = target.toString(),
            stamps = files.associate { it.toString() to SafeFiles.stamp(it) }, tracks = files.map { it.toString() }, format = "nsp", nsz = options.nsz,
            targetStamp = if (Files.exists(target)) SafeFiles.stamp(target) else null)), emptyList(), files.size)
    }
    private fun patchPreview(options: ScanOptions, token: StopToken): Preview {
        token.check()
        val source = SafeFiles.checked(options.root)
        val patch = SafeFiles.checked(requireNotNull(options.patch) { "Choose an IPS, UPS or BPS patch." })
        require(Files.size(patch) <= 128L * 1024 * 1024) { "Patch exceeds the 128 MiB safety limit." }
        val zipped = source.toString().endsWith(".zip", true)
        val name = if (zipped) ZippedRom.largestEntry(open = { Files.newInputStream(source) }, ensureActive = token::check).name.substringAfterLast('/') else source.fileName.toString()
        val resultName = RomPatcher.outputFileName(name, patch.fileName.toString())
        val targetName = if (zipped) resultName.substringBeforeLast('.') + ".zip" else resultName
        val wanted = SafeFiles.checked((options.output ?: source.parent).resolve(targetName))
        require(wanted != source && wanted != patch) { "The patched output must have a different path from its inputs." }
        val target = applyConflictPolicy(wanted, false, options.conflictPolicy, emptySet())
            ?: return Preview(emptyList(), listOf("Skipped ${source.fileName}: the output $wanted already exists"), 1)
        return Preview(listOf(WorkItem(tool = DesktopTool.Patch, title = source.fileName.toString(), source = source.toString(), target = target.toString(),
            patch = patch.toString(), stamps = listOf(source, patch).associate { it.toString() to SafeFiles.stamp(it) },
            targetStamp = if (Files.exists(target)) SafeFiles.stamp(target) else null)), emptyList(), 1)
    }
}

fun descriptorTracks(path: Path): List<Path> {
    require(Files.size(path) < 4 * 1024 * 1024) { "Disc descriptor is too large." }
    // Old CUE sheets are often in a Windows encoding rather than UTF-8; TextFiles reads both.
    val lines = TextFiles.decode(Files.readAllBytes(path)).lines()
    val names = if (path.toString().endsWith(".cue", true)) lines.mapNotNull { Regex("""(?i)^\s*FILE\s+(?:"([^"]+)"|(\S+))\s+\S+""").find(it)?.let { m -> m.groupValues[1].ifEmpty { m.groupValues[2] } } }
    else lines.drop(1).filter { it.isNotBlank() }.map { line ->
        val m = Regex("""^\s*\d+\s+\d+\s+\d+\s+\d+\s+(?:"([^"]+)"|(\S+))\s+\d+\s*$""").find(line)
        requireNotNull(m) { "Malformed GDI descriptor." }; m.groupValues[1].ifEmpty { m.groupValues[2] }
    }
    require(names.isNotEmpty()) { "No track files found in descriptor." }
    return names.map { name ->
        val track = SafeFiles.inside(path.parent, name.replace('\\', '/'))
        require(track.parent == path.parent && track != path) { "Track references must be in the descriptor's folder." }
        require(Files.isRegularFile(track, LinkOption.NOFOLLOW_LINKS)) { "Missing track: $name" }
        track
    }.distinct()
}
