package pup.app.mimir.ui

import android.app.Application
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pup.app.mimir.R
import pup.app.mimir.data.EsDeSystem
import pup.app.mimir.data.EsDeSystemsRepository
import pup.app.mimir.data.OperationCancellation
import pup.app.mimir.data.OperationStoppedException
import pup.app.mimir.data.PlanExecutor
import pup.app.mimir.data.RomPatchRunner
import pup.app.mimir.data.RomTreeRepository
import pup.app.mimir.data.StopRequest
import pup.app.mimir.data.UsageStatsStore
import pup.app.mimir.data.BackgroundWork
import pup.app.mimir.domain.ChdDiscType
import pup.app.mimir.domain.ChdPlanner
import pup.app.mimir.domain.ChdSystem
import pup.app.mimir.domain.ConverterTool
import pup.app.mimir.domain.FileOperation
import pup.app.mimir.domain.RomArchiveFormat
import pup.app.mimir.domain.FrontendPreset
import pup.app.mimir.domain.OperationPlan
import pup.app.mimir.domain.PatchException
import pup.app.mimir.domain.PatchFailure
import pup.app.mimir.domain.PatchFormat
import pup.app.mimir.domain.RomPatcher
import pup.app.mimir.domain.RunTally
import pup.app.mimir.domain.ToolMode
import pup.app.mimir.domain.UsageStats
import pup.app.mimir.domain.VitaAppIdPlanner
import pup.app.mimir.domain.VitaShortcutFormat

data class MimirUiState(
    val selectedFolderUri: Uri? = null,
    val selectedFolderName: String = "",
    val vitaOutputUri: Uri? = null,
    val vitaOutputName: String = "",
    val vitaShortcutFormat: VitaShortcutFormat = VitaShortcutFormat.Psvita,
    val vitaQuery: String = "",
    val vitaDatabaseSize: Int = 0,
    val vitaSearchResults: List<pup.app.mimir.domain.VitaApp> = emptyList(),
    val addedVitaShortcuts: Map<String, String> = emptyMap(),
    val selectedMode: ToolMode = ToolMode.MultiDiscOrganizer,
    val selectedPreset: FrontendPreset = FrontendPreset.Other,
    val romArchiveFormat: RomArchiveFormat = RomArchiveFormat.Zip,
    /** CD for NetherSX2 or DVD for ARMSX2, picked in the convert dialog when PS2 games are queued. */
    val ps2DiscType: ChdDiscType = ChdDiscType.Cd,
    val selectedConverterTool: ConverterTool = ConverterTool.Chd,
    val nszKeysConfigured: Boolean = false,
    val esDeRootUri: Uri? = null,
    val esDeRootName: String = "",
    val esDeSystems: List<EsDeSystem> = emptyList(),
    /** Converters set to delete each source file once its conversion succeeds. */
    val deleteOriginalTools: Set<ConverterTool> = emptySet(),
    val scanHiddenFolders: Boolean = false,
    val useDarkMode: Boolean = true,
    /** Home lists the tools as rows instead of the memory-card grid. */
    val homeListView: Boolean = true,
    val isBusy: Boolean = false,
    val scanProgressLabel: String? = null,
    val operationProgressLabel: String? = null,
    val operationProgress: Float? = null,
    val conversionReport: ConversionReport? = null,
    val currentJobProgress: Float? = null,
    val currentJobLabel: String? = null,
    val storageInfo: RomTreeRepository.StorageInfo? = null,
    /** Free space per device volume, for the header: internal storage and any SD card. */
    val volumes: List<RomTreeRepository.VolumeSpace> = emptyList(),
    val stopRequest: StopRequest = StopRequest.None,
    val previewCount: Int = 0,
    val previewPlan: OperationPlan? = null,
    val selectedChangePaths: Set<String> = emptySet(),
    val romPatch: RomPatchState = RomPatchState(),
    val usageStats: UsageStats = UsageStats(sinceMillis = 0L),
    val message: StatusMessage? = null,
)

/** The ROM Patcher's picks and where the patched copy will be written. */
data class RomPatchState(
    val rom: RomPatchRunner.PickedFile? = null,
    val patch: RomPatchRunner.PickedFile? = null,
    val format: PatchFormat? = null,
    /** The ROM's own folder, once Mimir holds write access to it. */
    val outputFolder: RomPatchRunner.OutputFolder? = null,
    val outputExists: Boolean = false,
) {
    val outputName: String?
        get() = if (rom != null && patch != null) RomPatcher.outputFileName(rom.name, patch.name) else null

    val ready: Boolean get() = outputName != null && outputFolder != null
}

/** A status line for the current tool; [isError] marks failures. */
data class StatusMessage(val text: String, val isError: Boolean = false)

data class ConversionReport(
    val completed: Int,
    val total: Int,
    val spaceSavedBytes: Long = 0L,
    /** Size of the converted sources before conversion; their outputs total this minus [spaceSavedBytes]. */
    val originalBytes: Long = 0L,
    val stopped: Boolean = false,
) {
    val newBytes: Long get() = originalBytes - spaceSavedBytes
}

class MimirViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = RomTreeRepository(application)
    private val strings = AppStrings(application)
    private val planBuilder = ToolPlanBuilder(repository, strings)
    private val executor = PlanExecutor(application)
    private val patchRunner = RomPatchRunner(application)
    private val esDeRepository = EsDeSystemsRepository(application)
    private val prefs = application.getSharedPreferences("mimir_prefs", 0)
    private val statsStore = UsageStatsStore(application)
    private var vitaCatalog: List<pup.app.mimir.domain.VitaApp> = emptyList()
    private var activeCancellation: OperationCancellation? = null
    private var esDeLatestRequested = false
    private val nszKeysFile = File(application.filesDir, NSZ_KEYS_RELATIVE_PATH)

    private val _uiState = MutableStateFlow(
        MimirUiState(
            selectedFolderUri = prefs.getString(KEY_URI, null)?.let(Uri::parse),
            selectedFolderName = prefs.getString(KEY_LABEL, null) ?: strings.text(R.string.no_rom_folder_selected),
            vitaOutputUri = prefs.getString(KEY_VITA_OUTPUT_URI, null)?.let(Uri::parse),
            vitaOutputName = prefs.getString(KEY_VITA_OUTPUT_LABEL, null) ?: strings.text(R.string.no_vita_output_directory_selected),
            vitaShortcutFormat = prefs.getString(KEY_VITA_SHORTCUT_FORMAT, null)
                ?.let { storedFormat -> VitaShortcutFormat.entries.find { it.name == storedFormat } }
                ?: VitaShortcutFormat.Psvita,
            nszKeysConfigured = nszKeysFile.isFile && nszKeysFile.length() > 0L,
            esDeRootUri = prefs.getString(KEY_ESDE_URI, null)?.let(Uri::parse),
            esDeRootName = prefs.getString(KEY_ESDE_LABEL, null) ?: strings.text(R.string.no_esde_folder_selected),
            scanHiddenFolders = prefs.getBoolean(KEY_SCAN_HIDDEN_FOLDERS, false),
            ps2DiscType = if (prefs.getBoolean(KEY_PS2_USE_DVD, false)) ChdDiscType.Dvd else ChdDiscType.Cd,
            deleteOriginalTools = ConverterTool.entries
                .filter { it.canDeleteOriginals && prefs.getBoolean(deleteOriginalsKey(it), false) }
                .toSet(),
            useDarkMode = prefs.getBoolean(KEY_DARK_MODE, true),
            homeListView = prefs.getBoolean(KEY_HOME_LIST_VIEW, true),
            usageStats = statsStore.load(),
        )
    )
    val uiState: StateFlow<MimirUiState> = _uiState.asStateFlow()

    init {
        // Checked at launch, so a folder lost to a reinstall asks to be picked again before any scan.
        forgetRomFolderIfAccessLost()
        // Anything left in the cache is from a batch that was killed. The check skips the rare case
        // where the screen was closed and reopened while a batch is still running.
        if (!BackgroundWork.active.value) {
            viewModelScope.launch(Dispatchers.IO) { runCatching { executor.clearLeftoverWork() } }
        }
        viewModelScope.launch(Dispatchers.IO) {
            val catalog = runCatching { repository.loadVitaShortcutCatalog() }.getOrElse { emptyList() }
            vitaCatalog = catalog
            val storage = _uiState.value.selectedFolderUri?.let(repository::storageInfo)
                ?: repository.primaryStorageInfo()
            _uiState.update {
                it.copy(
                    vitaDatabaseSize = catalog.size,
                    vitaSearchResults = emptyList(),
                    storageInfo = storage ?: it.storageInfo,
                    volumes = repository.deviceVolumes(),
                )
            }
            val existingOutputUri = _uiState.value.vitaOutputUri
            if (existingOutputUri != null) {
                refreshExistingVitaShortcuts(existingOutputUri)
            }
            _uiState.value.esDeRootUri?.let { rootUri ->
                val systems = runCatching {
                    val installed = esDeRepository.loadInstalled(rootUri)
                    val romRoot = _uiState.value.selectedFolderUri
                    if (romRoot == null) installed else {
                        val folders = esDeRepository.scanRomFolders(romRoot).map(String::lowercase).toSet()
                        installed.filter { it.name.lowercase() in folders }
                    }
                }.getOrElse { emptyList() }
                _uiState.update { it.copy(esDeSystems = systems) }
            }
        }
    }

    /** Re-reads the "nothing selected" placeholders after the app language changes. */
    fun onLanguageChanged() {
        _uiState.update {
            it.copy(
                selectedFolderName = prefs.getString(KEY_LABEL, null) ?: strings.text(R.string.no_rom_folder_selected),
                vitaOutputName = prefs.getString(KEY_VITA_OUTPUT_LABEL, null) ?: strings.text(R.string.no_vita_output_directory_selected),
                esDeRootName = prefs.getString(KEY_ESDE_LABEL, null) ?: strings.text(R.string.no_esde_folder_selected),
            )
        }
    }

    fun onEsDeFolderSelected(uri: Uri) {
        val label = treeLabel(uri)
        esDeLatestRequested = false
        prefs.edit()
            .putString(KEY_ESDE_URI, uri.toString())
            .putString(KEY_ESDE_LABEL, label)
            .apply()
        _uiState.update { it.copy(esDeRootUri = uri, esDeRootName = label, esDeSystems = emptyList(), message = null) }
        viewModelScope.launch(Dispatchers.IO) {
            val systems = runCatching {
                val installed = esDeRepository.loadInstalled(uri)
                val romRoot = _uiState.value.selectedFolderUri
                if (romRoot == null) {
                    installed
                } else {
                    val folders = esDeRepository.scanRomFolders(romRoot).map(String::lowercase).toSet()
                    installed.filter { it.name.lowercase() in folders }
                }
            }.getOrElse { emptyList() }
            _uiState.update { it.copy(esDeSystems = systems) }
        }
    }

    fun onEsDeSystemFolderSelected(name: String, uri: Uri) {
        val path = EsDeSystemsRepository.absolutePathForTreeUri(uri) ?: run {
            _uiState.update { it.copy(message = failure(R.string.msg_rom_path_unresolved)) }
            return
        }
        _uiState.update { state ->
            state.copy(esDeSystems = state.esDeSystems.map { system ->
                if (system.name == name) system.copy(romFolder = path) else system
            })
        }
    }

    fun defaultEsDeFolderUri(name: String): Uri? {
        val rootUri = _uiState.value.selectedFolderUri ?: return null
        val system = _uiState.value.esDeSystems.firstOrNull { it.name == name } ?: return null
        if (!system.isDefault) return null
        return EsDeSystemsRepository.childTreeUri(rootUri, system.romFolder)
    }

    fun refreshEsDeSystems() {
        val romRootUri = _uiState.value.selectedFolderUri
        if (_uiState.value.esDeRootUri == null) {
            _uiState.update { it.copy(message = info(R.string.msg_select_esde_first)) }
            return
        }
        if (romRootUri == null) {
            _uiState.update { it.copy(message = info(R.string.msg_select_rom_root_find)) }
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isBusy = true, message = info(R.string.msg_esde_downloading)) }
            runCatching {
                val catalog = esDeRepository.fetchLatest()
                esDeRepository.systemsForRomFolders(catalog, esDeRepository.scanRomFolders(romRootUri))
            }
                .onSuccess { systems ->
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            esDeSystems = mergeEsDeOverrides(systems, it.esDeSystems),
                            message = StatusMessage(strings.plural(R.plurals.msg_esde_downloaded, systems.size, systems.size)),
                        )
                    }
                    esDeLatestRequested = true
                }
                .onFailure { error ->
                    Log.e(TAG, "Unable to download ES-DE systems", error)
                    _uiState.update { it.copy(isBusy = false, message = failure(error, R.string.msg_esde_download_failed)) }
                }
        }
    }

    fun applyEsDeSystems() {
        val rootUri = _uiState.value.esDeRootUri
        val systems = _uiState.value.esDeSystems
        val romRootUri = _uiState.value.selectedFolderUri
        if (rootUri == null) {
            _uiState.update { it.copy(message = info(R.string.msg_select_esde_first)) }
            return
        }
        if (systems.isEmpty()) {
            _uiState.update { it.copy(message = info(R.string.msg_esde_download_first)) }
            return
        }
        if (romRootUri == null) {
            _uiState.update { it.copy(message = info(R.string.msg_select_rom_root_map)) }
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isBusy = true, message = info(R.string.msg_esde_installing)) }
            runCatching {
                if (esDeLatestRequested) {
                    esDeRepository.installLatest(
                        rootUri = rootUri,
                        systems = systems,
                    )
                } else {
                    esDeRepository.installCurrent(
                    rootUri = rootUri,
                    systems = systems,
                    )
                }
            }
                .onSuccess { count ->
                    esDeLatestRequested = false
                    _uiState.update { it.copy(isBusy = false, message = StatusMessage(strings.plural(R.plurals.msg_esde_installed, count, count))) }
                }
                .onFailure { error ->
                    Log.e(TAG, "Unable to install ES-DE systems", error)
                    _uiState.update { it.copy(isBusy = false, message = failure(error, R.string.msg_esde_install_failed)) }
                }
        }
    }

    fun updatePreset(preset: FrontendPreset) {
        _uiState.update {
            it.copy(selectedPreset = preset, previewPlan = null, selectedChangePaths = emptySet(), message = null)
        }
    }

    fun updateRomArchiveFormat(format: RomArchiveFormat) {
        _uiState.update {
            if (it.isBusy || it.romArchiveFormat == format) return@update it
            it.copy(
                romArchiveFormat = format,
                previewPlan = null,
                previewCount = 0,
                selectedChangePaths = emptySet(),
                conversionReport = null,
                message = null,
            )
        }
    }

    /** "Use DVD converter (for ARMSX2)" in the convert dialog; applyChanges applies it to queued PS2 games. */
    fun updatePs2UseDvd(useDvd: Boolean) {
        prefs.edit().putBoolean(KEY_PS2_USE_DVD, useDvd).apply()
        _uiState.update { it.copy(ps2DiscType = if (useDvd) ChdDiscType.Dvd else ChdDiscType.Cd) }
    }

    fun updateConverterTool(tool: ConverterTool) {
        _uiState.update {
            it.copy(
                selectedConverterTool = tool,
                conversionReport = null,
                previewPlan = null,
                previewCount = 0,
                selectedChangePaths = emptySet(),
                message = null,
            )
        }
    }

    /** Remembers each converter's "Delete original files" choice separately. */
    fun updateDeleteOriginals(tool: ConverterTool, enabled: Boolean) {
        if (!tool.canDeleteOriginals) return
        prefs.edit().putBoolean(deleteOriginalsKey(tool), enabled).apply()
        _uiState.update {
            // This choice is made in the final conversion dialog, so keep the current scan and
            // selection intact. applyChanges applies the value to the queued operations.
            val tools = if (enabled) it.deleteOriginalTools + tool else it.deleteOriginalTools - tool
            it.copy(deleteOriginalTools = tools, message = null)
        }
    }

    /** CHDMan keeps its original key, so the choice made before 1.2.0 carries over. */
    private fun deleteOriginalsKey(tool: ConverterTool): String =
        if (tool == ConverterTool.Chd) KEY_DELETE_ORIGINAL_CHD_FILES else "delete_original_files_${tool.name}"

    fun stopNow() {
        activeCancellation?.stopNow()
        _uiState.update { it.copy(stopRequest = StopRequest.Now, message = info(R.string.msg_stopping)) }
    }

    fun stopAfterCurrentConversion() {
        activeCancellation?.stopAfterCurrent()
        _uiState.update { it.copy(stopRequest = StopRequest.AfterCurrent, message = info(R.string.msg_stop_after_current)) }
    }

    fun updateScanHiddenFolders(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SCAN_HIDDEN_FOLDERS, enabled).apply()
        _uiState.update {
            it.copy(
                scanHiddenFolders = enabled,
                previewPlan = null,
                selectedChangePaths = emptySet(),
                message = null,
            )
        }
    }

    fun updateMode(mode: ToolMode) {
        _uiState.update {
            it.copy(
                selectedMode = mode,
                // A finished run's report belongs to the tool that ran it.
                conversionReport = null,
                previewPlan = null,
                previewCount = 0,
                selectedChangePaths = emptySet(),
                message = null,
            )
        }
    }

    fun updateVitaQuery(query: String) {
        _uiState.update {
            it.copy(
                vitaQuery = query,
                vitaSearchResults = filterVitaCatalog(query),
                message = null,
            )
        }
    }

    fun updateVitaShortcutFormat(format: VitaShortcutFormat) {
        prefs.edit().putString(KEY_VITA_SHORTCUT_FORMAT, format.name).apply()
        _uiState.update {
            it.copy(vitaShortcutFormat = format, addedVitaShortcuts = emptyMap(), message = null)
        }
        _uiState.value.vitaOutputUri?.let { outputUri ->
            viewModelScope.launch(Dispatchers.IO) {
                refreshExistingVitaShortcuts(outputUri, format)
            }
        }
    }

    fun updateChangeSelection(detailPath: String, selected: Boolean) {
        _uiState.update { state ->
            if (state.previewPlan?.changes?.any { it.detailPath == detailPath } != true) {
                state
            } else {
                state.copy(
                    selectedChangePaths = if (selected) {
                        state.selectedChangePaths + detailPath
                    } else {
                        state.selectedChangePaths - detailPath
                    },
                )
            }
        }
    }

    fun selectAllChanges() {
        _uiState.update { state ->
            val plan = state.previewPlan ?: return@update state
            state.copy(selectedChangePaths = plan.changes
                .filterNot { state.selectedMode == ToolMode.Converter && it.targetAlreadyExists }
                .mapTo(linkedSetOf()) { it.detailPath })
        }
    }

    fun deselectAllChanges() {
        _uiState.update { it.copy(selectedChangePaths = emptySet()) }
    }

    fun addVitaShortcut(app: pup.app.mimir.domain.VitaApp) {
        val outputUri = _uiState.value.vitaOutputUri ?: run {
            _uiState.update { it.copy(message = info(R.string.msg_select_vita_output_first)) }
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isBusy = true, message = null) }
            val existingEntries = repository.scanTree(outputUri)
            val plan = VitaAppIdPlanner.buildPlan(
                apps = listOf(app),
                existingEntries = existingEntries,
                format = _uiState.value.vitaShortcutFormat,
            )
            if (plan.changes.isEmpty()) {
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        message = StatusMessage(plan.conflicts.firstOrNull() ?: strings.text(R.string.msg_vita_add_unable, app.title), isError = true),
                    )
                }
                return@launch
            }
            val targetPath = plan.changes.single().targetFiles.single()
            executor.apply(outputUri, plan)
                .onSuccess {
                    _uiState.update { state ->
                        state.copy(
                            isBusy = false,
                            addedVitaShortcuts = state.addedVitaShortcuts + (app.titleId to targetPath),
                            message = info(R.string.msg_vita_added, app.title),
                        )
                    }
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(isBusy = false, message = failure(error, R.string.msg_vita_add_failed))
                    }
                }
        }
    }

    fun removeVitaShortcut(app: pup.app.mimir.domain.VitaApp) {
        val outputUri = _uiState.value.vitaOutputUri ?: return
        val targetPath = _uiState.value.addedVitaShortcuts[app.titleId] ?: return
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isBusy = true, message = null) }
            executor.deleteOutputFile(outputUri, targetPath)
                .onSuccess {
                    _uiState.update { state ->
                        state.copy(
                            isBusy = false,
                            addedVitaShortcuts = state.addedVitaShortcuts - app.titleId,
                            message = info(R.string.msg_vita_removed, app.title),
                        )
                    }
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(isBusy = false, message = failure(error, R.string.msg_vita_remove_failed))
                    }
                }
        }
    }

    fun updateDarkMode(enabled: Boolean) {
        prefs.edit()
            .putBoolean(KEY_DARK_MODE, enabled)
            .apply()
        _uiState.update { it.copy(useDarkMode = enabled) }
    }

    fun updateHomeListView(enabled: Boolean) {
        prefs.edit()
            .putBoolean(KEY_HOME_LIST_VIEW, enabled)
            .apply()
        _uiState.update { it.copy(homeListView = enabled) }
    }

    fun onFolderSelected(uri: Uri) {
        val label = treeLabel(uri)
        prefs.edit()
            .putString(KEY_URI, uri.toString())
            .putString(KEY_LABEL, label)
            .apply()
        _uiState.update {
            it.copy(
                selectedFolderUri = uri,
                selectedFolderName = label,
                previewPlan = null,
                selectedChangePaths = emptySet(),
                storageInfo = repository.storageInfo(uri),
                volumes = repository.deviceVolumes(),
                message = null,
            )
        }
    }

    /**
     * Forgets the saved ROM folder when Android no longer lets Mimir read it, and asks for it again.
     * Without this, every scan fails with "Permission denial" until the folder is picked again.
     * Returns true when the folder was forgotten.
     */
    private fun forgetRomFolderIfAccessLost(): Boolean {
        val uri = _uiState.value.selectedFolderUri ?: return false
        if (repository.hasFolderAccess(uri)) return false
        val lostName = _uiState.value.selectedFolderName
        prefs.edit().remove(KEY_URI).remove(KEY_LABEL).apply()
        _uiState.update {
            it.copy(
                selectedFolderUri = null,
                selectedFolderName = strings.text(R.string.no_rom_folder_selected),
                previewPlan = null,
                selectedChangePaths = emptySet(),
                message = failure(R.string.msg_rom_folder_access_lost, lostName),
            )
        }
        return true
    }

    fun onVitaOutputSelected(uri: Uri) {
        val label = treeLabel(uri)
        prefs.edit()
            .putString(KEY_VITA_OUTPUT_URI, uri.toString())
            .putString(KEY_VITA_OUTPUT_LABEL, label)
            .apply()
        _uiState.update {
            it.copy(
                vitaOutputUri = uri,
                vitaOutputName = label,
                addedVitaShortcuts = emptyMap(),
                message = null,
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            refreshExistingVitaShortcuts(uri)
        }
    }

    fun onNszKeysSelected(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isBusy = true, message = null) }
            runCatching {
                val parent = nszKeysFile.parentFile
                    ?: error(strings.text(R.string.msg_keys_directory_failed))
                require(parent.exists() || parent.mkdirs()) { strings.text(R.string.msg_keys_directory_failed) }
                val temporary = File(parent, "prod.keys.importing")
                getApplication<Application>().contentResolver.openInputStream(uri).use { input ->
                    requireNotNull(input) { strings.text(R.string.msg_keys_unreadable) }
                    temporary.outputStream().use { output -> input.copyTo(output) }
                }
                require(temporary.length() > 0L) { strings.text(R.string.msg_keys_empty) }
                if (!temporary.renameTo(nszKeysFile)) {
                    temporary.copyTo(nszKeysFile, overwrite = true)
                    require(temporary.delete()) { strings.text(R.string.msg_keys_finish_failed) }
                }
            }
                .onSuccess {
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            nszKeysConfigured = true,
                            message = info(R.string.msg_keys_imported),
                        )
                    }
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(isBusy = false, message = failure(error, R.string.msg_keys_import_failed))
                    }
                }
        }
    }

    fun onPatchRomSelected(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val rom = patchRunner.describe(uri)
                rom to patchRunner.outputFolderFor(rom)
            }
                .onSuccess { (rom, folder) ->
                    _uiState.update {
                        it.copy(romPatch = it.romPatch.copy(rom = rom, outputFolder = folder, outputExists = false), message = null)
                    }
                    refreshPatchOutput()
                }
                .onFailure { error -> _uiState.update { it.copy(message = failure(error, R.string.msg_patch_read_failed)) } }
        }
    }

    fun onPatchFileSelected(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { patchRunner.describe(uri) to patchRunner.detectFormat(uri) }
                .onSuccess { (patch, format) ->
                    if (format == null) {
                        _uiState.update { it.copy(message = failure(R.string.msg_patch_unknown_format, patch.name)) }
                        return@onSuccess
                    }
                    _uiState.update {
                        it.copy(romPatch = it.romPatch.copy(patch = patch, format = format, outputExists = false), message = null)
                    }
                    refreshPatchOutput()
                }
                .onFailure { error -> _uiState.update { it.copy(message = failure(error, R.string.msg_patch_read_failed)) } }
        }
    }

    /** The user granted a folder because Mimir could not yet write beside the picked ROM. */
    fun onPatchFolderGranted(uri: Uri) {
        val rom = _uiState.value.romPatch.rom ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val folder = runCatching { patchRunner.outputFolderFromGrant(rom, uri) }.getOrNull()
            if (folder == null) {
                _uiState.update { it.copy(message = failure(R.string.msg_patch_folder_unwritable)) }
                return@launch
            }
            _uiState.update { it.copy(romPatch = it.romPatch.copy(outputFolder = folder), message = null) }
            refreshPatchOutput()
        }
    }

    fun applyPatch() {
        val patchState = _uiState.value.romPatch
        val rom = patchState.rom ?: return
        val patch = patchState.patch ?: return
        val folder = patchState.outputFolder ?: return
        val outputName = patchState.outputName ?: return
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update {
                it.copy(isBusy = true, operationProgressLabel = strings.text(R.string.msg_patching, rom.name), operationProgress = null, message = null)
            }
            runCatching { patchRunner.patch(rom, patch, folder, outputName) }
                .onSuccess {
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            operationProgressLabel = null,
                            volumes = repository.deviceVolumes(),
                            romPatch = it.romPatch.copy(outputExists = true),
                            message = info(R.string.msg_patched, outputName, folder.label),
                        )
                    }
                }
                .onFailure { error ->
                    Log.e(PATCH_TAG, "Unable to patch ${rom.name}", error)
                    val message = when {
                        error is PatchException -> failure(patchFailureText(error.failure))
                        error is OutOfMemoryError -> failure(R.string.msg_patch_too_large)
                        else -> failure(error, R.string.msg_patch_failed)
                    }
                    _uiState.update { it.copy(isBusy = false, operationProgressLabel = null, message = message) }
                }
        }
    }

    fun scan() {
        val currentState = _uiState.value
        val mode = currentState.selectedMode
        val romUri = currentState.selectedFolderUri

        when (mode) {
            ToolMode.MultiDiscOrganizer, ToolMode.RomZipper, ToolMode.Converter -> {
                if (romUri == null) {
                    _uiState.update { it.copy(message = info(R.string.msg_select_rom_folder_first)) }
                    return
                }
                if (forgetRomFolderIfAccessLost()) return
                if (mode == ToolMode.Converter &&
                    currentState.selectedConverterTool.needsProdKeys &&
                    !currentState.nszKeysConfigured
                ) {
                    _uiState.update { it.copy(message = info(R.string.msg_import_keys_first)) }
                    return
                }
            }
            ToolMode.VitaAppIds, ToolMode.EsDeSystems, ToolMode.RomPatcher -> return
        }

        viewModelScope.launch(Dispatchers.IO) {
            val cancellation = OperationCancellation()
            activeCancellation = cancellation
            _uiState.update {
                it.copy(
                    isBusy = true,
                    scanProgressLabel = planBuilder.initialLabel(currentState),
                    message = null,
                    stopRequest = StopRequest.None,
                )
            }
            runCatching {
                val plan = planBuilder.build(
                    state = currentState,
                    romUri = requireNotNull(romUri),
                    cancellation = cancellation,
                    onProgressLabel = { label -> _uiState.update { it.copy(scanProgressLabel = label) } },
                )
                val previewCount = plan.changes.size
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        scanProgressLabel = null,
                        previewCount = previewCount,
                        previewPlan = plan,
                        storageInfo = if (mode == ToolMode.Converter) {
                            repository.storageInfo(requireNotNull(romUri))
                        } else it.storageInfo,
                        selectedChangePaths = plan.changes
                            .filterNot { mode == ToolMode.Converter && it.targetAlreadyExists }
                            .mapTo(linkedSetOf()) { it.detailPath },
                        message = when {
                            plan.changes.isEmpty() -> StatusMessage(plan.notice ?: plan.conflicts.firstOrNull() ?: planBuilder.emptyResultText(currentState))
                            else -> plan.notice?.let(::StatusMessage)
                        },
                        stopRequest = StopRequest.None,
                    )
                }
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        scanProgressLabel = null,
                        stopRequest = StopRequest.None,
                        message = if (error is OperationStoppedException) info(R.string.msg_scan_stopped) else failure(error, R.string.msg_scan_failed),
                    )
                }
            }
            if (activeCancellation === cancellation) activeCancellation = null
        }
    }

    fun applyChanges() {
        val current = _uiState.value
        val plan = current.previewPlan
            ?.forSelectedChanges(current.selectedChangePaths)
            ?.withDeleteOriginalFiles(current.deleteOriginalTools)
            ?.withPs2DiscType(current.ps2DiscType)
            ?.takeIf { it.operations.isNotEmpty() }
            ?: return
        val uri = when (plan.mode) {
            ToolMode.VitaAppIds -> current.vitaOutputUri
            ToolMode.EsDeSystems, ToolMode.RomPatcher -> null
            else -> current.selectedFolderUri
        } ?: return
        val converter = current.selectedConverterTool.takeIf { plan.mode == ToolMode.Converter }
        val showsConversionReport = plan.mode == ToolMode.Converter || plan.mode == ToolMode.RomZipper
        viewModelScope.launch(Dispatchers.IO) {
            val cancellation = OperationCancellation()
            activeCancellation = cancellation
            // Stats are saved after every finished game, so a stop, failure or crash keeps them.
            val statsKey = UsageStats.keyFor(plan.mode, converter).takeIf { UsageStats.savesSpace(plan.mode, converter) }
            val tally = RunTally()
            // Keeps the app running while the screen is off or another app is open (see BackgroundWork).
            BackgroundWork.begin(getApplication<Application>())
            _uiState.update {
                it.copy(
                    isBusy = true,
                    operationProgressLabel = applyProgressLabel(plan.mode, 0, plan.operations.size),
                    operationProgress = 0f,
                    message = null,
                    conversionReport = if (showsConversionReport) {
                        ConversionReport(completed = 0, total = plan.operations.size)
                    } else {
                        it.conversionReport
                    },
                    currentJobProgress = if (plan.mode == ToolMode.Converter) 0f else null,
                    currentJobLabel = if (plan.mode == ToolMode.Converter) null else it.currentJobLabel,
                    stopRequest = StopRequest.None,
                )
            }
            executor.apply(
                rootUri = uri,
                plan = plan,
                onProgress = { completed, total, saved, original ->
                    if (statsKey != null) {
                        val added = tally.advance(plan.completedChanges(completed), saved)
                        recordUsage(statsKey, added.games, added.spaceSavedBytes)
                    }
                    _uiState.update {
                        it.copy(
                            operationProgressLabel = applyProgressLabel(plan.mode, completed, total),
                            operationProgress = completed.toFloat() / total,
                            conversionReport = if (showsConversionReport) {
                                ConversionReport(
                                    completed = completed,
                                    total = total,
                                    spaceSavedBytes = saved,
                                    originalBytes = original,
                                )
                            } else {
                                it.conversionReport
                            },
                            currentJobProgress = if (plan.mode == ToolMode.Converter) 0f else null,
                        )
                    }
                },
                onCurrentOperationProgress = { progress ->
                    if (plan.mode == ToolMode.Converter) {
                        _uiState.update { it.copy(currentJobProgress = progress) }
                    }
                },
                onOperationStarted = { operation ->
                    if (operation is FileOperation.ConvertToChd || operation is FileOperation.ConvertWithTool) {
                        val sourcePath = when (operation) {
                            is FileOperation.ConvertToChd -> operation.sourcePath
                            is FileOperation.ConvertWithTool -> operation.sourcePath
                            else -> error("Unsupported converter operation.")
                        }
                        _uiState.update {
                            it.copy(
                                currentJobLabel = sourcePath
                                    .substringAfterLast('/')
                                    .substringBeforeLast('.'),
                            )
                        }
                    }
                },
                cancellation = cancellation,
            )
                .also { BackgroundWork.end() }
                .onSuccess { result ->
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            volumes = repository.deviceVolumes(),
                            operationProgressLabel = null,
                            operationProgress = null,
                            currentJobProgress = null,
                            currentJobLabel = null,
                            conversionReport = if (showsConversionReport) {
                                ConversionReport(
                                    completed = result.completedOperations,
                                    total = plan.operations.size,
                                    spaceSavedBytes = result.spaceSavedBytes,
                                    originalBytes = result.originalBytes,
                                    stopped = result.stopped,
                                )
                            } else {
                                it.conversionReport
                            },
                            stopRequest = StopRequest.None,
                            message = if (result.stopped) {
                                StatusMessage(
                                    strings.plural(R.plurals.msg_stopped_after, plan.operations.size, result.completedOperations, plan.operations.size),
                                )
                            } else {
                                info(R.string.msg_changes_applied)
                            },
                        )
                    }
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            volumes = repository.deviceVolumes(),
                            operationProgressLabel = null,
                            operationProgress = null,
                            currentJobProgress = null,
                            currentJobLabel = null,
                            conversionReport = if (showsConversionReport) {
                                ConversionReport(
                                    completed = it.conversionReport?.completed ?: 0,
                                    total = plan.operations.size,
                                    // Keep what the finished conversions saved before the failure or stop.
                                    spaceSavedBytes = it.conversionReport?.spaceSavedBytes ?: 0L,
                                    originalBytes = it.conversionReport?.originalBytes ?: 0L,
                                    stopped = error is OperationStoppedException,
                                )
                            } else {
                                it.conversionReport
                            },
                            stopRequest = StopRequest.None,
                            message = if (error is OperationStoppedException) {
                                info(R.string.msg_conversion_stopped)
                            } else {
                                failure(error, R.string.msg_apply_failed)
                            },
                        )
                    }
                }
            if (activeCancellation === cancellation) activeCancellation = null
        }
    }

    companion object {
        private const val TAG = "Mimir.ESDE"
        private const val PATCH_TAG = "Mimir.Patcher"
        private const val KEY_URI = "rom_tree_uri"
        private const val KEY_LABEL = "rom_tree_label"
        private const val KEY_VITA_OUTPUT_URI = "vita_output_uri"
        private const val KEY_VITA_OUTPUT_LABEL = "vita_output_label"
        private const val KEY_ESDE_URI = "esde_root_uri"
        private const val KEY_ESDE_LABEL = "esde_root_label"
        private const val KEY_VITA_SHORTCUT_FORMAT = "vita_shortcut_format"
        private const val KEY_DARK_MODE = "dark_mode"
        private const val KEY_HOME_LIST_VIEW = "home_list_view_v2" // v2: the list became the default, so earlier grid choices start over
        private const val KEY_SCAN_HIDDEN_FOLDERS = "scan_hidden_folders"
        private const val KEY_PS2_USE_DVD = "chd_ps2_use_dvd"
        private const val KEY_DELETE_ORIGINAL_CHD_FILES = "delete_original_chd_files"
        private const val NSZ_KEYS_RELATIVE_PATH = "nsz/prod.keys"
        private const val MAX_VITA_RESULTS = 40
    }

    private fun info(@StringRes id: Int, vararg args: Any) = StatusMessage(strings.text(id, *args))

    /** Clears the Stats totals for good; the screen asks first. */
    fun resetStats() {
        val stats = statsStore.reset()
        _uiState.update { it.copy(usageStats = stats) }
    }

    private fun recordUsage(key: String, games: Int, spaceSavedBytes: Long) {
        if (games <= 0 && spaceSavedBytes == 0L) return
        val stats = statsStore.record(key, games, spaceSavedBytes)
        _uiState.update { it.copy(usageStats = stats) }
    }

    /** Checks whether the patched copy's name is already taken in the ROM's folder. */
    private fun refreshPatchOutput() {
        val patchState = _uiState.value.romPatch
        val folder = patchState.outputFolder ?: return
        val name = patchState.outputName ?: return
        val exists = runCatching { patchRunner.outputExists(folder, name) }.getOrDefault(false)
        _uiState.update {
            if (it.romPatch.outputFolder != folder || it.romPatch.outputName != name) it
            else it.copy(romPatch = it.romPatch.copy(outputExists = exists))
        }
    }

    @StringRes
    private fun patchFailureText(failure: PatchFailure): Int = when (failure) {
        PatchFailure.UnknownFormat -> R.string.msg_patch_not_supported
        PatchFailure.Malformed -> R.string.msg_patch_malformed
        PatchFailure.PatchDamaged -> R.string.msg_patch_damaged
        PatchFailure.WrongRom -> R.string.msg_patch_wrong_rom
        PatchFailure.ResultMismatch -> R.string.msg_patch_result_mismatch
        PatchFailure.TooLarge -> R.string.msg_patch_too_large
    }

    private fun failure(@StringRes id: Int, vararg args: Any) = StatusMessage(strings.text(id, *args), isError = true)

    private fun failure(error: Throwable, @StringRes fallback: Int) =
        StatusMessage(error.message ?: strings.text(fallback), isError = true)

    private fun treeLabel(uri: Uri): String =
        DocumentsContract.getTreeDocumentId(uri).substringAfterLast(':')

    private fun OperationPlan.withPs2DiscType(discType: ChdDiscType): OperationPlan = copy(
        changes = changes.map { change ->
            change.copy(operations = change.operations.map { ChdPlanner.withPs2DiscType(it, discType) })
        },
        operations = operations.map { ChdPlanner.withPs2DiscType(it, discType) },
    )

    private fun OperationPlan.withDeleteOriginalFiles(tools: Set<ConverterTool>): OperationPlan {
        if (mode != ToolMode.Converter) return this
        fun update(operation: FileOperation): FileOperation = when (operation) {
            is FileOperation.ConvertToChd -> operation.copy(deleteOriginalFiles = ConverterTool.Chd in tools)
            is FileOperation.ConvertWithTool -> operation.copy(
                deleteOriginalFile = operation.tool.canDeleteOriginals && operation.tool in tools,
            )
            else -> operation
        }
        return copy(
            changes = changes.map { change ->
                change.copy(operations = change.operations.map(::update))
            },
            operations = operations.map(::update),
        )
    }

    private fun filterVitaCatalog(query: String): List<pup.app.mimir.domain.VitaApp> {
        val normalized = query.trim().lowercase()
        if (normalized.isBlank()) {
            return emptyList()
        }
        val matches = vitaCatalog.filter { app ->
            app.title.lowercase().contains(normalized) || app.titleId.lowercase().contains(normalized)
        }
        return matches.take(MAX_VITA_RESULTS)
    }

    private fun mergeEsDeOverrides(
        latest: List<EsDeSystem>,
        existing: List<EsDeSystem>,
    ): List<EsDeSystem> {
        val existingByName = existing.associateBy { it.name }
        return latest.map { system ->
            val prior = existingByName[system.name]
            if (prior != null && !prior.isDefault && prior.romFolder.isNotBlank()) {
                system.copy(romFolder = prior.romFolder)
            } else {
                system
            }
        }
    }

    private fun applyProgressLabel(mode: ToolMode, completed: Int, total: Int): String {
        val activity = when (mode) {
            ToolMode.MultiDiscOrganizer -> strings.text(R.string.apply_activity_organizing)
            ToolMode.RomZipper -> strings.text(R.string.apply_activity_zipping)
            ToolMode.Converter -> strings.text(R.string.apply_activity_converting, _uiState.value.selectedConverterTool.displayName)
            ToolMode.VitaAppIds -> strings.text(R.string.apply_activity_shortcuts)
            ToolMode.EsDeSystems -> strings.text(R.string.apply_activity_esde)
            ToolMode.RomPatcher -> strings.text(R.string.apply_activity_patching)
        }
        return strings.text(R.string.apply_progress, activity, completed, total)
    }

    private suspend fun refreshExistingVitaShortcuts(
        uri: Uri,
        format: VitaShortcutFormat = _uiState.value.vitaShortcutFormat,
    ) {
        val existing = runCatching { repository.loadExistingVitaShortcuts(uri, format) }.getOrElse { emptyMap() }
        _uiState.update { it.copy(addedVitaShortcuts = existing) }
    }
}
