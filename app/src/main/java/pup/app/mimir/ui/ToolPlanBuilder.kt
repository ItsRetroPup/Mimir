package pup.app.mimir.ui

import android.net.Uri
import pup.app.mimir.R
import pup.app.mimir.data.OperationCancellation
import pup.app.mimir.data.OperationStoppedException
import pup.app.mimir.data.RomTreeRepository
import pup.app.mimir.domain.ChangePlanner
import pup.app.mimir.domain.ChdPlanner
import pup.app.mimir.domain.ConverterTool
import pup.app.mimir.domain.DiscTrackMoves
import pup.app.mimir.domain.NativeConverterPlanner
import pup.app.mimir.domain.OperationPlan
import pup.app.mimir.domain.RomScanner
import pup.app.mimir.domain.RomZipperPlanner
import pup.app.mimir.domain.ToolMode

/** Scans the selected ROM folder the way the active tool needs and builds its preview plan. */
class ToolPlanBuilder(
    private val repository: RomTreeRepository,
    private val strings: AppStrings,
) {
    fun initialLabel(state: MimirUiState): String = when (state.selectedMode) {
        ToolMode.MultiDiscOrganizer -> strings.text(R.string.scan_start_multidisc)
        ToolMode.RomZipper -> strings.text(R.string.scan_start_zip)
        ToolMode.Converter -> strings.text(R.string.scan_start_tool, state.selectedConverterTool.displayName)
        ToolMode.VitaAppIds -> strings.text(R.string.scan_start_files)
        ToolMode.EsDeSystems, ToolMode.RomPatcher -> ""
    }

    /** Shown when a scan finds nothing for the active tool. */
    fun emptyResultText(state: MimirUiState): String = when (state.selectedMode) {
        ToolMode.MultiDiscOrganizer -> strings.text(R.string.msg_none_multidisc)
        ToolMode.RomZipper -> strings.text(R.string.msg_none_zip)
        ToolMode.Converter -> strings.text(R.string.msg_none_converter, state.selectedConverterTool.displayName)
        ToolMode.VitaAppIds -> strings.text(R.string.msg_none_vita)
        ToolMode.EsDeSystems -> strings.text(R.string.msg_none_esde)
        ToolMode.RomPatcher -> ""
    }

    fun build(
        state: MimirUiState,
        romUri: Uri,
        cancellation: OperationCancellation,
        onProgressLabel: (String) -> Unit,
    ): OperationPlan {
        val onFileScanned: (Int) -> Unit = { scannedFiles ->
            if (scannedFiles % SCAN_PROGRESS_UPDATE_INTERVAL == 0) onProgressLabel(scannedLabel(state, scannedFiles))
        }
        val shouldStop = cancellation::shouldInterruptCurrentOperation
        return when (state.selectedMode) {
            ToolMode.MultiDiscOrganizer -> {
                val entries = repository.scanTree(
                    rootUri = romUri,
                    scanHiddenFolders = state.scanHiddenFolders,
                    onFileScanned = onFileScanned,
                    shouldStop = shouldStop,
                )
                onProgressLabel(strings.plural(R.plurals.scan_checking_multidisc, entries.size, entries.size))
                val plan = ChangePlanner.buildPlan(scanResult = RomScanner.scan(entries), preset = state.selectedPreset)
                // A CUE or GDI only works beside its tracks, so read each sheet and move them together.
                DiscTrackMoves.complete(plan, entries) { path ->
                    if (shouldStop()) null else repository.readSmallTextFile(romUri, path)
                }.also { if (shouldStop()) throw OperationStoppedException("Scan stopped by user.") }
            }

            ToolMode.RomZipper -> {
                val entries = repository.scanTree(rootUri = romUri, onFileScanned = onFileScanned, shouldStop = shouldStop)
                onProgressLabel(strings.plural(R.plurals.scan_checking_zip, entries.size, entries.size))
                RomZipperPlanner.buildPlan(entries, state.romArchiveFormat)
            }

            ToolMode.Converter -> if (state.selectedConverterTool == ConverterTool.Chd) {
                // Every system's folders in one scan; each game keeps the system its folder names.
                val entriesBySystem = repository.scanChdSystems(
                    rootUri = romUri,
                    onFileScanned = onFileScanned,
                    shouldStop = shouldStop,
                )
                val found = entriesBySystem.values.sumOf { it.size }
                onProgressLabel(strings.plural(R.plurals.scan_checking_tool, found, found, ConverterTool.Chd.displayName))
                val plan = ChdPlanner.buildPlan(
                    entriesBySystem = entriesBySystem,
                    ps2DiscType = state.ps2DiscType,
                    deleteOriginalFiles = ConverterTool.Chd in state.deleteOriginalTools,
                )
                // Say why .cdi files were left out, so they don't look missed.
                val unconvertible = ChdPlanner.unconvertibleImageCount(entriesBySystem)
                if (unconvertible > 0) {
                    plan.copy(notice = strings.plural(R.plurals.msg_chd_cdi_skipped, unconvertible, unconvertible))
                } else {
                    plan
                }
            } else {
                val tool = state.selectedConverterTool
                val scannedEntries = repository.scanChdTree(
                    rootUri = romUri,
                    folderAliases = tool.folderAliases,
                    supportedExtensions = tool.sourceExtensions,
                    outputExtension = tool.outputExtension,
                    onFileScanned = onFileScanned,
                    shouldStop = shouldStop,
                )
                onProgressLabel(strings.plural(R.plurals.scan_checking_tool, scannedEntries.size, scannedEntries.size, tool.displayName))
                // Azahar can't read encrypted or already-compressed 3DS ROMs, so they are left out here.
                val azaharScan = if (tool == ConverterTool.AzaharZcci) {
                    repository.splitAzaharImages(romUri, scannedEntries, shouldStop)
                } else {
                    null
                }
                val entries = when {
                    tool == ConverterTool.XboxXiso -> repository.filterXboxImagesNeedingXiso(romUri, scannedEntries, shouldStop)
                    azaharScan != null -> azaharScan.entries
                    else -> scannedEntries
                }
                val plan = NativeConverterPlanner.buildPlan(entries, tool)
                val skippedImages = scannedEntries.size - entries.size
                when {
                    tool == ConverterTool.XboxXiso && plan.changes.isEmpty() && skippedImages > 0 ->
                        // Say why the .iso files found were left out, rather than "nothing found".
                        plan.copy(conflicts = listOf(strings.plural(R.plurals.msg_xiso_all_trimmed, skippedImages, skippedImages)))

                    azaharScan != null -> plan.copy(notice = azaharNotice(azaharScan))

                    else -> plan
                }
            }

            ToolMode.VitaAppIds, ToolMode.EsDeSystems, ToolMode.RomPatcher -> error("This tool does not use ROM scanning.")
        }
    }

    /** Says why 3DS ROMs were left out of an Azahar plan, or null when none were. */
    private fun azaharNotice(scan: RomTreeRepository.AzaharScan): String? = listOfNotNull(
        scan.encryptedCount.takeIf { it > 0 }?.let { strings.plural(R.plurals.msg_zcci_encrypted_skipped, it, it) },
        scan.alreadyCompressedCount.takeIf { it > 0 }?.let { strings.plural(R.plurals.msg_zcci_compressed_skipped, it, it) },
    ).joinToString(" ").ifEmpty { null }

    private fun scannedLabel(state: MimirUiState, scannedFiles: Int): String {
        val activity = when (state.selectedMode) {
            ToolMode.MultiDiscOrganizer -> strings.text(R.string.scan_activity_multidisc)
            ToolMode.RomZipper -> strings.text(R.string.scan_activity_zip)
            ToolMode.Converter -> strings.text(R.string.scan_activity_tool, state.selectedConverterTool.displayName)
            ToolMode.VitaAppIds -> strings.text(R.string.scan_activity_files)
            ToolMode.EsDeSystems, ToolMode.RomPatcher -> ""
        }
        return strings.plural(R.plurals.scan_files_checked, scannedFiles, activity, scannedFiles)
    }

    private companion object {
        const val SCAN_PROGRESS_UPDATE_INTERVAL = 25
    }
}
