package pup.app.mimir.domain

/** Builds a non-destructive CHD conversion plan. CHDMan keeps the source image intact. */
object ChdPlanner {
    /**
     * Plans every system found in one scan. [ps2DiscType] is the only choice the user makes:
     * PS2 games convert as CD for NetherSX2 or DVD for ARMSX2; every other system has one right answer.
     */
    fun buildPlan(
        entriesBySystem: Map<ChdSystem, List<RomEntry>>,
        ps2DiscType: ChdDiscType,
        deleteOriginalFiles: Boolean,
    ): OperationPlan {
        val changes = mutableListOf<PlannedChange>()
        val conflicts = mutableListOf<String>()
        val existingPaths = entriesBySystem.values.flatten().associateBy { it.relativePath.lowercase() }
        val reservedPaths = mutableSetOf<String>()

        ChdSystem.entries.forEach { system ->
            val discType = system.discType(ps2DiscType)
            entriesBySystem[system].orEmpty()
                .filter { it.extension() in system.supportedExtensions }
                .sortedBy { it.relativePath.lowercase() }
                .forEach { entry ->
                    val generatedTargetPath = "${entry.relativePath.substringBeforeLast('.', entry.relativePath)}.chd"
                    val targetPath = existingPaths[generatedTargetPath.lowercase()]?.relativePath ?: generatedTargetPath
                    if (!reservedPaths.add(targetPath.lowercase())) {
                        conflicts += "Skipped ${entry.fileName}: another selected image would create $targetPath"
                        return@forEach
                    }
                    val operation = FileOperation.ConvertToChd(
                        sourcePath = entry.relativePath,
                        targetPath = targetPath,
                        system = system,
                        discType = discType,
                        deleteOriginalFiles = deleteOriginalFiles,
                    )
                    changes += PlannedChange(
                        title = entry.fileName,
                        sourceFiles = listOf(entry.relativePath),
                        targetFiles = listOf(targetPath),
                        detailLabel = system.displayName,
                        detailPath = targetPath,
                        operations = listOf(operation),
                        sourceSizeBytes = entry.sizeBytes,
                        targetAlreadyExists = targetPath.lowercase() in existingPaths,
                    )
                }
        }

        return OperationPlan(
            mode = ToolMode.Converter,
            changes = changes,
            operations = changes.flatMap(PlannedChange::operations),
            conflicts = conflicts.distinct(),
        )
    }

    /** Plans a single system, as when its folder is the only one scanned. */
    fun buildPlan(
        entries: List<RomEntry>,
        system: ChdSystem,
        discType: ChdDiscType,
        deleteOriginalFiles: Boolean,
    ): OperationPlan = buildPlan(
        entriesBySystem = mapOf(system to entries),
        ps2DiscType = if (system == ChdSystem.PlayStation2) discType else ChdDiscType.Cd,
        deleteOriginalFiles = deleteOriginalFiles,
    )

    /** How many scanned images CHDMan can't convert, such as Dreamcast .cdi files. The plan leaves them out. */
    fun unconvertibleImageCount(entriesBySystem: Map<ChdSystem, List<RomEntry>>): Int =
        entriesBySystem.entries.sumOf { (system, entries) ->
            entries.count { it.extension() in system.unconvertibleExtensions }
        }

    /**
     * Image extensions that only one system reads, such as .gdi for the Dreamcast. These can be
     * matched to their system without a system folder. Unconvertible images (.cdi) count too, so a
     * scan can still say why they were left out.
     */
    val extensionsWithOneSystem: Map<String, ChdSystem> by lazy {
        ChdSystem.entries
            .flatMap { system -> (system.supportedExtensions + system.unconvertibleExtensions).map { it to system } }
            .groupBy({ it.first }, { it.second })
            .filterValues { it.size == 1 }
            .mapValues { it.value.single() }
    }

    /**
     * Sorts images found outside any system folder by their extension. Existing .chd files are kept
     * alongside so the plan can still mark overwrites, but only when there is something to convert.
     */
    fun groupBySignature(entries: List<RomEntry>): Map<ChdSystem, List<RomEntry>> {
        val bySystem = entries
            .mapNotNull { entry -> extensionsWithOneSystem[entry.extension()]?.let { it to entry } }
            .groupBy({ it.first }, { it.second })
        if (bySystem.isEmpty()) return emptyMap()
        val existingChds = entries.filter { it.extension() == "chd" }
        val firstSystem = bySystem.keys.first()
        return bySystem.mapValues { (system, found) -> if (system == firstSystem) found + existingChds else found }
    }

    /** Switches every queued PS2 conversion to [ps2DiscType], chosen in the convert dialog. */
    fun withPs2DiscType(operation: FileOperation, ps2DiscType: ChdDiscType): FileOperation =
        if (operation is FileOperation.ConvertToChd && operation.system == ChdSystem.PlayStation2) {
            operation.copy(discType = ps2DiscType)
        } else {
            operation
        }

    private fun RomEntry.extension(): String =
        fileName.substringAfterLast('.', "").lowercase()
}
