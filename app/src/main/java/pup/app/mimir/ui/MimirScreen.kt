package pup.app.mimir.ui

import pup.app.mimir.data.RomTreeRepository
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.clickable
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Gavel
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.QueryStats
import androidx.compose.material.icons.outlined.SdCard
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import pup.app.mimir.R
import pup.app.mimir.data.StopRequest
import pup.app.mimir.domain.ChdDiscType
import pup.app.mimir.domain.ChdSystem
import pup.app.mimir.domain.FileOperation
import pup.app.mimir.domain.ConverterTool
import pup.app.mimir.domain.RomArchiveFormat
import pup.app.mimir.domain.FrontendPreset
import pup.app.mimir.domain.ToolMode
import pup.app.mimir.domain.VitaApp
import pup.app.mimir.domain.VitaShortcutFormat

@Composable
internal fun MimirScreen(
    uiState: MimirUiState,
    onSelectFolder: () -> Unit,
    onSelectVitaOutput: () -> Unit,
    onSelectNszKeys: () -> Unit,
    onSelectEsDeFolder: () -> Unit,
    onRefreshEsDeSystems: () -> Unit,
    onApplyEsDeSystems: () -> Unit,
    onPickEsDeSystemFolder: (String) -> Unit,
    onModeSelected: (ToolMode) -> Unit,
    onPresetSelected: (FrontendPreset) -> Unit,
    onRomArchiveFormatSelected: (RomArchiveFormat) -> Unit,
    onPs2UseDvdChanged: (Boolean) -> Unit,
    onConverterToolSelected: (ConverterTool) -> Unit,
    onDeleteOriginalsChanged: (ConverterTool, Boolean) -> Unit,
    onScanHiddenFoldersChanged: (Boolean) -> Unit,
    onDarkModeToggled: (Boolean) -> Unit,
    onHomeListViewToggled: (Boolean) -> Unit,
    onVitaQueryChanged: (String) -> Unit,
    onVitaShortcutFormatSelected: (VitaShortcutFormat) -> Unit,
    onVitaShortcutAdd: (VitaApp) -> Unit,
    onVitaShortcutRemove: (VitaApp) -> Unit,
    onChangeSelection: (String, Boolean) -> Unit,
    onSelectAllChanges: () -> Unit,
    onDeselectAllChanges: () -> Unit,
    onStart: () -> Unit,
    onApply: () -> Unit,
    onStopNow: () -> Unit,
    onStopAfterCurrent: () -> Unit,
    onSelectPatchRom: () -> Unit,
    onSelectPatchFile: () -> Unit,
    onGrantPatchFolder: () -> Unit,
    onApplyPatch: () -> Unit,
    onResetStats: () -> Unit,
) {
    val context = LocalContext.current
    val palette = LocalMimirPalette.current
    var currentSection by rememberSaveable { mutableStateOf(AppSection.Home) }
    var showApplyConfirmation by rememberSaveable { mutableStateOf(false) }
    var showEsDeConfirmation by rememberSaveable { mutableStateOf(false) }
    var showPatchConfirmation by rememberSaveable { mutableStateOf(false) }
    var showResetStats by rememberSaveable { mutableStateOf(false) }
    var pendingVitaAdd by remember { mutableStateOf<VitaApp?>(null) }
    var pendingVitaRemove by remember { mutableStateOf<VitaApp?>(null) }
    var showAbout by rememberSaveable { mutableStateOf(false) }
    var showLanguage by rememberSaveable { mutableStateOf(false) }
    var queueSortOption by rememberSaveable { mutableStateOf(QueueSortOption.NameAscending.name) }
    val openUrl: (String) -> Unit = { url ->
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }
    val selectTool: (ToolEntry) -> Unit = { tool ->
        onModeSelected(tool.mode)
        tool.converter?.let(onConverterToolSelected)
        currentSection = tool.section
    }
    val goHome = {
        currentSection = if (toolFor(currentSection)?.converter?.needsProdKeys == true) AppSection.Switch else AppSection.Home
    }
    BackHandler(enabled = currentSection != AppSection.Home, onBack = goHome)

    // With a controller or keyboard, focus starts on the screen's first control, or on the save
    // block you came back from; touch input never shows focus.
    val contentFocus = remember { FocusRequester() }
    val returnFocus = remember { FocusRequester() }
    var lastToolSection by rememberSaveable { mutableStateOf<AppSection?>(null) }
    val inputModeManager = LocalInputModeManager.current
    LaunchedEffect(currentSection) {
        snapshotFlow { inputModeManager.inputMode }.first { it == InputMode.Keyboard }
        val returning = currentSection == AppSection.Home && lastToolSection != null
        if (returning) returnFocus.requestFocus() else contentFocus.requestFocus()
        if (currentSection != AppSection.Home) lastToolSection = currentSection
    }

    val tool = toolFor(currentSection)
    // Stats and Licenses are pages opened from the footer: no tool, just a title and Back.
    val pageTitle = when (currentSection) {
        AppSection.Stats -> R.string.stats
        AppSection.Licenses -> R.string.licenses
        else -> null
    }
    val onPage = pageTitle != null
    val ink = tool?.ink?.resolve(palette) ?: palette.edge
    val legend = if (onPage) {
        listOfNotNull(
            LegendAction("B", stringResource(R.string.legend_back), onClick = goHome),
            // Y resets Stats, through a confirmation; there is nothing to reset until a tool has run.
            LegendAction(
                "Y",
                stringResource(R.string.legend_reset_stats),
                enabled = uiState.usageStats.tools.isNotEmpty(),
                onClick = { showResetStats = true },
            ).takeIf { currentSection == AppSection.Stats },
        )
    } else legendFor(
        tool = tool,
        uiState = uiState,
        onHome = goHome,
        onToggleHomeView = { onHomeListViewToggled(!uiState.homeListView) },
        onScan = onStart,
        onApply = { showApplyConfirmation = true },
        onDownloadEsDe = onRefreshEsDeSystems,
        onInstallEsDe = { showEsDeConfirmation = true },
        onPatch = { showPatchConfirmation = true },
    )
    // X and Y run the legend's actions, as a console's face buttons would.
    val faceButtons = Modifier.onPreviewKeyEvent { event ->
        val letter = when (event.key) {
            Key.ButtonX -> "X"
            Key.ButtonY -> "Y"
            else -> return@onPreviewKeyEvent false
        }
        val action = legend.firstOrNull { it.letter == letter && it.onClick != null } ?: return@onPreviewKeyEvent false
        if (event.type == KeyEventType.KeyUp && action.enabled) action.onClick?.invoke()
        true
    }

    InkTheme(ink) {
        Box(
            Modifier
                .fillMaxSize()
                .consoleField(palette)
                .then(faceButtons),
        ) {
            Scaffold(
                containerColor = Color.Transparent,
                topBar = {
                    HeaderStrip(
                        crumb = when {
                            tool != null -> stringResource(tool.toolName)
                            pageTitle != null -> stringResource(pageTitle)
                            else -> null
                        },
                        uiState = uiState,
                        contentFocus = contentFocus,
                        onHome = goHome,
                        onToggleTheme = { onDarkModeToggled(!uiState.useDarkMode) },
                    )
                },
                bottomBar = {
                    LegendBar(legend) {
                        if (tool?.converter?.needsProdKeys == true && uiState.nszKeysConfigured) {
                            FooterLink(
                                Icons.Outlined.Key,
                                stringResource(R.string.action_replace_keys),
                                onClick = onSelectNszKeys,
                                enabled = !uiState.isBusy,
                            )
                        } else if (tool == null && !onPage) {
                            // Each link takes its natural width. When they don't all fit beside the legend with their
                            // labels, they show icons only (see LegendBar). They don't share the space by weight,
                            // which would cut long labels short even when there is room overall.
                            FooterLink(
                                Icons.Outlined.Info,
                                stringResource(R.string.about_mimir),
                                onClick = { showAbout = true },
                            )
                            FooterLink(
                                Icons.Outlined.Translate,
                                stringResource(R.string.language),
                                onClick = { showLanguage = true },
                            )
                            FooterLink(
                                Icons.Outlined.QueryStats,
                                stringResource(R.string.stats),
                                onClick = { currentSection = AppSection.Stats },
                                modifier = if (lastToolSection == AppSection.Stats) Modifier.focusRequester(returnFocus) else Modifier,
                            )
                            FooterLink(
                                Icons.Outlined.Gavel,
                                stringResource(R.string.licenses),
                                onClick = { currentSection = AppSection.Licenses },
                                modifier = if (lastToolSection == AppSection.Licenses) Modifier.focusRequester(returnFocus) else Modifier,
                            )
                        }
                    }
                },
            ) { innerPadding ->
                if (currentSection == AppSection.Duplicates) {
                    DuplicateScreen(contentFocus, Modifier.padding(innerPadding))
                } else if (currentSection == AppSection.Library) {
                    LibraryScreen(contentFocus, Modifier.padding(innerPadding))
                } else if (currentSection == AppSection.Switch) {
                    HomeScreen(contentFocus, lastToolSection, returnFocus, selectTool,
                        modifier = Modifier.padding(innerPadding), listView = uiState.homeListView, availableTools = switchTools)
                } else if (currentSection == AppSection.Ps4) {
                    Ps4Screen(contentFocus, Modifier.padding(innerPadding))
                } else if (currentSection == AppSection.Stats) {
                    StatsScreen(uiState.usageStats, contentFocus, Modifier.padding(innerPadding))
                } else if (currentSection == AppSection.Licenses) {
                    LicensesScreen(contentFocus, onOpenUrl = openUrl, modifier = Modifier.padding(innerPadding))
                } else if (tool == null) {
                    HomeScreen(
                        contentFocus = contentFocus,
                        returnSection = lastToolSection,
                        returnFocus = returnFocus,
                        listView = uiState.homeListView,
                        onOpen = selectTool,
                        modifier = Modifier.padding(innerPadding),
                    )
                } else {
                    ToolScreen(
                        tool = tool,
                        uiState = uiState,
                        contentFocus = contentFocus,
                        queueSortOption = QueueSortOption.valueOf(queueSortOption),
                        onQueueSortOptionChanged = { queueSortOption = it.name },
                        onSelectFolder = onSelectFolder,
                        onSelectVitaOutput = onSelectVitaOutput,
                        onSelectNszKeys = onSelectNszKeys,
                        onSelectEsDeFolder = onSelectEsDeFolder,
                        onPickEsDeSystemFolder = onPickEsDeSystemFolder,
                        onPresetSelected = onPresetSelected,
                        onRomArchiveFormatSelected = onRomArchiveFormatSelected,
                        onScanHiddenFoldersChanged = onScanHiddenFoldersChanged,
                        onVitaQueryChanged = onVitaQueryChanged,
                        onVitaShortcutFormatSelected = onVitaShortcutFormatSelected,
                        onVitaShortcutAdd = { pendingVitaAdd = it },
                        onVitaShortcutRemove = { pendingVitaRemove = it },
                        onChangeSelection = onChangeSelection,
                        onSelectAllChanges = onSelectAllChanges,
                        onDeselectAllChanges = onDeselectAllChanges,
                        onStopNow = onStopNow,
                        onStopAfterCurrent = onStopAfterCurrent,
                        onSelectPatchRom = onSelectPatchRom,
                        onSelectPatchFile = onSelectPatchFile,
                        onGrantPatchFolder = onGrantPatchFolder,
                        modifier = Modifier.padding(innerPadding),
                    )
                }
            }
        }

        if (showApplyConfirmation) {
            val converterTool = uiState.selectedConverterTool
            val offersDeleteOriginals = uiState.selectedMode == ToolMode.Converter && converterTool.canDeleteOriginals
            ApplyConfirmationDialog(
                mode = uiState.selectedMode,
                converterTool = uiState.selectedConverterTool,
                archiveFormat = uiState.romArchiveFormat,
                changeCount = uiState.selectedChangePaths.size,
                existingOutputCount = uiState.previewPlan?.changes
                    ?.count { it.targetAlreadyExists && it.detailPath in uiState.selectedChangePaths }
                    ?: 0,
                deleteOriginalFiles = converterTool in uiState.deleteOriginalTools,
                // Offered only when the queue holds PS2 games, the one system with a CD/DVD choice.
                offersPs2Dvd = uiState.previewPlan?.changes.orEmpty().any { change ->
                    change.detailPath in uiState.selectedChangePaths &&
                        change.operations.any { it is FileOperation.ConvertToChd && it.system == ChdSystem.PlayStation2 }
                },
                ps2UseDvd = uiState.ps2DiscType == ChdDiscType.Dvd,
                enabled = !uiState.isBusy,
                onDismiss = { showApplyConfirmation = false },
                onConfirm = { deleteOriginals, ps2UseDvd ->
                    if (offersDeleteOriginals) onDeleteOriginalsChanged(converterTool, deleteOriginals)
                    onPs2UseDvdChanged(ps2UseDvd)
                    showApplyConfirmation = false
                    onApply()
                },
            )
        }

        if (showEsDeConfirmation) {
            EsDeInstallDialog(
                systemCount = uiState.esDeSystems.size,
                onDismiss = { showEsDeConfirmation = false },
                onConfirm = {
                    showEsDeConfirmation = false
                    onApplyEsDeSystems()
                },
            )
        }

        val patch = uiState.romPatch
        val patchOutputName = patch.outputName
        if (showPatchConfirmation && patch.rom != null && patch.patch != null && patchOutputName != null) {
            RomPatchDialog(
                romName = patch.rom.name,
                patchName = patch.patch.name,
                outputName = patchOutputName,
                folderLabel = patch.outputFolder?.label.orEmpty(),
                replacesExisting = patch.outputExists,
                onDismiss = { showPatchConfirmation = false },
                onConfirm = {
                    showPatchConfirmation = false
                    onApplyPatch()
                },
            )
        }

        pendingVitaAdd?.let { app ->
            VitaShortcutAddDialog(
                app = app,
                format = uiState.vitaShortcutFormat,
                onDismiss = { pendingVitaAdd = null },
                onConfirm = {
                    pendingVitaAdd = null
                    onVitaShortcutAdd(app)
                },
            )
        }

        if (showAbout) {
            AboutDialog(onOpenUrl = openUrl, onDismiss = { showAbout = false })
        }

        if (showResetStats) {
            ResetStatsDialog(
                onDismiss = { showResetStats = false },
                onConfirm = {
                    showResetStats = false
                    onResetStats()
                },
            )
        }

        if (showLanguage) {
            LanguageDialog(onDismiss = { showLanguage = false })
        }

        pendingVitaRemove?.let { app ->
            VitaShortcutRemoveDialog(
                app = app,
                onDismiss = { pendingVitaRemove = null },
                onConfirm = {
                    pendingVitaRemove = null
                    onVitaShortcutRemove(app)
                },
            )
        }
    }
}

/** What the face buttons do on the current screen; the legend bar draws exactly this list. */
@Composable
private fun legendFor(
    tool: ToolEntry?,
    uiState: MimirUiState,
    onHome: () -> Unit,
    onToggleHomeView: () -> Unit,
    onScan: () -> Unit,
    onApply: () -> Unit,
    onDownloadEsDe: () -> Unit,
    onInstallEsDe: () -> Unit,
    onPatch: () -> Unit,
): List<LegendAction> {
    if (tool == null) {
        return listOf(
            LegendAction("A", stringResource(R.string.legend_open)),
            // Names the view X switches to, so the label says what pressing it will do.
            LegendAction(
                "X",
                stringResource(if (uiState.homeListView) R.string.legend_grid_view else R.string.legend_list_view),
                onClick = onToggleHomeView,
            ),
        )
    }
    val idle = !uiState.isBusy
    val selected = uiState.selectedChangePaths.size
    return buildList {
        add(LegendAction("A", stringResource(R.string.legend_select)))
        add(LegendAction("B", stringResource(R.string.legend_back), onClick = onHome))
        when (tool.mode) {
            ToolMode.VitaAppIds -> Unit
            ToolMode.RomPatcher -> add(
                LegendAction(
                    "Y",
                    stringResource(R.string.legend_patch),
                    enabled = idle && uiState.romPatch.ready,
                    emphasised = uiState.romPatch.ready,
                    onClick = onPatch,
                ),
            )
            ToolMode.EsDeSystems -> {
                add(LegendAction("X", stringResource(R.string.legend_download), enabled = idle && uiState.esDeRootUri != null, onClick = onDownloadEsDe))
                add(
                    LegendAction(
                        "Y",
                        stringResource(R.string.legend_install),
                        enabled = idle && uiState.esDeSystems.isNotEmpty(),
                        emphasised = uiState.esDeSystems.isNotEmpty(),
                        onClick = onInstallEsDe,
                    ),
                )
            }
            else -> {
                val keysReady = tool.converter?.needsProdKeys != true || uiState.nszKeysConfigured
                add(
                    LegendAction(
                        "X",
                        stringResource(R.string.legend_scan),
                        enabled = idle && uiState.selectedFolderUri != null && keysReady,
                        emphasised = selected == 0 && uiState.selectedFolderUri != null,
                        onClick = onScan,
                    ),
                )
                add(
                    LegendAction(
                        "Y",
                        when {
                            selected == 0 && tool.mode == ToolMode.Converter -> stringResource(R.string.legend_convert_idle)
                            selected == 0 -> stringResource(R.string.legend_apply_idle)
                            tool.mode == ToolMode.Converter -> pluralStringResource(R.plurals.legend_convert, selected, selected)
                            else -> pluralStringResource(R.plurals.legend_apply, selected, selected)
                        },
                        enabled = idle && selected > 0,
                        emphasised = selected > 0,
                        onClick = onApply,
                    ),
                )
            }
        }
    }
}

@Composable
private fun HeaderStrip(
    /** The open page's name after the Mimir name, or null on home. */
    crumb: String?,
    uiState: MimirUiState,
    contentFocus: FocusRequester,
    onHome: () -> Unit,
    onToggleTheme: () -> Unit,
) {
    val palette = LocalMimirPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .heightIn(min = 52.dp)
            .focusProperties { down = contentFocus },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // The breadcrumb takes the remaining width and truncates, so the storage readouts never get pushed off.
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (crumb != null) {
                IconButton(onClick = onHome, modifier = Modifier.focusRing(CircleShape)) {
                    Icon(Icons.Outlined.Home, contentDescription = stringResource(R.string.go_home), tint = palette.text)
                }
            }
            MimirMark(Modifier.size(34.dp), contentDescription = stringResource(R.string.app_logo))
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge, color = palette.text, maxLines = 1)
            if (crumb != null) {
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = palette.textMuted)
                Text(
                    crumb,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        uiState.volumes.forEach { volume -> VolumeReadout(volume) }
        IconButton(onClick = onToggleTheme, modifier = Modifier.focusRing(CircleShape)) {
            Icon(
                if (uiState.useDarkMode) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                contentDescription = stringResource(R.string.toggle_dark_mode),
                tint = palette.text,
            )
        }
    }
}

/** One volume's free space: its icon, used space as the memory card's block meter, and what is left. */
@Composable
private fun VolumeReadout(volume: RomTreeRepository.VolumeSpace) {
    val palette = LocalMimirPalette.current
    val storage = volume.info
    val (icon, name) = when (volume.kind) {
        RomTreeRepository.VolumeKind.Internal -> Icons.Outlined.PhoneAndroid to stringResource(R.string.storage_internal)
        RomTreeRepository.VolumeKind.SdCard -> Icons.Outlined.SdCard to stringResource(R.string.storage_sd_card)
    }
    val free = stringResource(R.string.storage_free_header, formatBytes(storage.freeBytes))
    Row(
        modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = "$name, $free" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, contentDescription = null, tint = palette.textMuted, modifier = Modifier.size(18.dp))
        BlockProgressBar(
            progress = 1f - storage.freeBytes.toFloat() / storage.totalBytes.coerceAtLeast(1L),
            modifier = Modifier.width(56.dp),
            blocks = 8,
            height = 8.dp,
            ink = palette.textMuted,
        )
        Text(
            free,
            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
            color = palette.textMuted,
            maxLines = 1,
        )
    }
}

/**
 * A tool page as the memory card's data view: setup on the left (what to read and how), the data
 * itself on the right (what Mimir found and will write). Narrow screens stack the two.
 */
@Composable
private fun ToolScreen(
    tool: ToolEntry,
    uiState: MimirUiState,
    contentFocus: FocusRequester,
    queueSortOption: QueueSortOption,
    onQueueSortOptionChanged: (QueueSortOption) -> Unit,
    onSelectFolder: () -> Unit,
    onSelectVitaOutput: () -> Unit,
    onSelectNszKeys: () -> Unit,
    onSelectEsDeFolder: () -> Unit,
    onPickEsDeSystemFolder: (String) -> Unit,
    onPresetSelected: (FrontendPreset) -> Unit,
    onRomArchiveFormatSelected: (RomArchiveFormat) -> Unit,
    onScanHiddenFoldersChanged: (Boolean) -> Unit,
    onVitaQueryChanged: (String) -> Unit,
    onVitaShortcutFormatSelected: (VitaShortcutFormat) -> Unit,
    onVitaShortcutAdd: (VitaApp) -> Unit,
    onVitaShortcutRemove: (VitaApp) -> Unit,
    onChangeSelection: (String, Boolean) -> Unit,
    onSelectAllChanges: () -> Unit,
    onDeselectAllChanges: () -> Unit,
    onStopNow: () -> Unit,
    onStopAfterCurrent: () -> Unit,
    onSelectPatchRom: () -> Unit,
    onSelectPatchFile: () -> Unit,
    onGrantPatchFolder: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val idle = !uiState.isBusy
    val setup: @Composable ColumnScope.() -> Unit = {
        SetupPanel {
            when (tool.mode) {
                ToolMode.VitaAppIds -> {
                    FolderRow(
                        label = stringResource(R.string.vita_output_directory),
                        folderName = uiState.vitaOutputName,
                        onSelect = onSelectVitaOutput,
                        buttonModifier = Modifier.focusRequester(contentFocus),
                    )
                    VitaFormatOptions(uiState.vitaShortcutFormat, enabled = idle, onSelected = onVitaShortcutFormatSelected)
                }
                ToolMode.RomPatcher -> RomPatchOptions(
                    state = uiState.romPatch,
                    enabled = idle,
                    onSelectRom = onSelectPatchRom,
                    onSelectPatch = onSelectPatchFile,
                    buttonModifier = Modifier.focusRequester(contentFocus),
                )
                ToolMode.EsDeSystems -> {
                    FolderRow(
                        label = stringResource(R.string.esde_selected_folder),
                        folderName = uiState.esDeRootName,
                        onSelect = onSelectEsDeFolder,
                        enabled = idle,
                        buttonModifier = Modifier.focusRequester(contentFocus),
                    )
                    PanelRule()
                    FolderRow(
                        label = stringResource(R.string.esde_rom_root),
                        folderName = uiState.selectedFolderName,
                        onSelect = onSelectFolder,
                        enabled = idle,
                        primary = false,
                    )
                }
                else -> {
                    FolderRow(
                        label = stringResource(R.string.control_selected_rom_folder),
                        folderName = uiState.selectedFolderName,
                        onSelect = onSelectFolder,
                        enabled = idle,
                        buttonModifier = Modifier.focusRequester(contentFocus),
                    )
                    when (tool.section) {
                        AppSection.Zipper -> RomArchiveOptions(
                            selectedFormat = uiState.romArchiveFormat,
                            enabled = idle,
                            onSelected = onRomArchiveFormatSelected,
                        )
                        AppSection.Organizer -> OrganizerOptions(
                            selectedPreset = uiState.selectedPreset,
                            onPresetSelected = onPresetSelected,
                            scanHiddenFolders = uiState.scanHiddenFolders,
                            onScanHiddenFoldersChanged = onScanHiddenFoldersChanged,
                            enabled = idle,
                        )
                        AppSection.Nsz, AppSection.NspNsz, AppSection.XciXcz, AppSection.XczXci -> if (!uiState.nszKeysConfigured) {
                            NszKeysImportRow(enabled = idle, onSelect = onSelectNszKeys)
                        }
                        else -> Unit
                    }
                }
            }
        }
        // Status lives under the setup panel, so the scan results start at the top of their column.
        DataPaneProgress(uiState, onStopNow, onStopAfterCurrent)
        if (idle && (tool.mode == ToolMode.Converter || tool.mode == ToolMode.RomZipper)) {
            uiState.conversionReport?.let { report ->
                // RomZipper's archives aren't conversions, so its report counts compressed ROMs.
                val completedText = if (tool.mode == ToolMode.RomZipper) R.plurals.report_completed_zips else R.plurals.report_completed
                ConversionReportPanel(report, completedText = completedText)
            }
        }
        uiState.message?.let { StatusLine(it) }
    }
    val data: @Composable ColumnScope.() -> Unit = {
        when (tool.mode) {
            ToolMode.VitaAppIds -> VitaDatabasePane(
                vitaQuery = uiState.vitaQuery,
                databaseSize = uiState.vitaDatabaseSize,
                searchResults = uiState.vitaSearchResults,
                addedShortcuts = uiState.addedVitaShortcuts,
                isBusy = uiState.isBusy,
                onVitaQueryChanged = onVitaQueryChanged,
                onAdd = onVitaShortcutAdd,
                onRemove = onVitaShortcutRemove,
            )
            ToolMode.EsDeSystems -> EsDeSystemsPane(uiState.esDeSystems, isBusy = uiState.isBusy, onPickFolder = onPickEsDeSystemFolder)
            ToolMode.RomPatcher -> {
                val palette = LocalMimirPalette.current
                RomPatchPane(uiState.romPatch, isBusy = uiState.isBusy, onGrantFolder = onGrantPatchFolder) {
                    SaveBlockArt(tool.art, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f), hole = palette.fieldTop, modifier = Modifier.size(96.dp))
                }
            }
            else -> ScanResults(
                tool = tool,
                uiState = uiState,
                queueSortOption = queueSortOption,
                onQueueSortOptionChanged = onQueueSortOptionChanged,
                onChangeSelection = onChangeSelection,
                onSelectAllChanges = onSelectAllChanges,
                onDeselectAllChanges = onDeselectAllChanges,
            )
        }
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        if (maxWidth >= 700.dp) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Column(
                    modifier = Modifier
                        // Narrower setup column, so the scan results get the room.
                        .weight(0.34f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 12.dp)
                        .focusGroup(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    content = setup,
                )
                Column(
                    modifier = Modifier
                        .weight(0.66f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 12.dp)
                        .focusGroup(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    content = data,
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp)
                    .focusGroup(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                setup()
                data()
            }
        }
    }
}

/** A running scan, apply or conversion, shown in place at the top of the data pane. */
@Composable
private fun DataPaneProgress(uiState: MimirUiState, onStopNow: () -> Unit, onStopAfterCurrent: () -> Unit) {
    val report = uiState.conversionReport
    if (uiState.selectedMode == ToolMode.Converter && uiState.isBusy && report != null) {
        ConversionProgressPanel(
            report = report,
            currentJobLabel = uiState.currentJobLabel,
            currentJobProgress = uiState.currentJobProgress ?: 0f,
            canStopAfterCurrent = uiState.operationProgressLabel != null && uiState.stopRequest == StopRequest.None,
            stopNowEnabled = uiState.stopRequest != StopRequest.Now,
            onStopNow = onStopNow,
            onStopAfterCurrent = onStopAfterCurrent,
        )
        return
    }
    val label = uiState.operationProgressLabel ?: uiState.scanProgressLabel
    if (label != null) {
        ProgressPanel(label, progress = if (uiState.operationProgressLabel != null) uiState.operationProgress else null)
    } else if (uiState.isBusy) {
        BlockProgressBar(progress = null)
    }
}

@Composable
private fun ScanResults(
    tool: ToolEntry,
    uiState: MimirUiState,
    queueSortOption: QueueSortOption,
    onQueueSortOptionChanged: (QueueSortOption) -> Unit,
    onChangeSelection: (String, Boolean) -> Unit,
    onSelectAllChanges: () -> Unit,
    onDeselectAllChanges: () -> Unit,
) {
    val palette = LocalMimirPalette.current
    val plan = uiState.previewPlan
    val enabled = !uiState.isBusy
    if (plan == null || plan.changes.isEmpty()) {
        if (uiState.isBusy) return
        val art: @Composable () -> Unit = {
            SaveBlockArt(tool.art, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f), hole = palette.fieldTop, modifier = Modifier.size(96.dp))
        }
        when {
            uiState.selectedFolderUri == null -> EmptyPane(
                title = stringResource(R.string.data_no_folder_title),
                body = stringResource(R.string.data_no_folder_body),
                art = art,
            )
            plan == null -> EmptyPane(
                title = stringResource(R.string.data_not_scanned_title),
                body = stringResource(R.string.data_not_scanned_body, uiState.selectedFolderName),
                art = art,
            )
            else -> EmptyPane(
                title = stringResource(R.string.data_nothing_found_title),
                body = stringResource(R.string.data_nothing_found_body),
                art = art,
            )
        }
        return
    }
    PlanHeader(
        plan = plan,
        previewCount = uiState.previewCount,
        selectedPaths = uiState.selectedChangePaths,
        storageInfo = uiState.storageInfo,
        sortOption = queueSortOption,
        enabled = enabled,
        onSortOptionChanged = onQueueSortOptionChanged,
        onSelectAll = onSelectAllChanges,
        onDeselectAll = onDeselectAllChanges,
    )
    if (plan.mode == ToolMode.Converter) {
        ConversionQueueList(
            plan = plan,
            selectedPaths = uiState.selectedChangePaths,
            sortOption = queueSortOption,
            enabled = enabled,
            onChangeSelection = onChangeSelection,
        )
    } else {
        val largest = plan.changes.maxOfOrNull { it.sourceSizeBytes }?.coerceAtLeast(1L) ?: 1L
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            plan.changes.forEach { change ->
                ChangeRow(
                    plan = plan,
                    change = change,
                    selected = change.detailPath in uiState.selectedChangePaths,
                    enabled = enabled,
                    largest = largest,
                    onSelectedChange = { selected -> onChangeSelection(change.detailPath, selected) },
                )
            }
        }
    }
}

/**
 * An action at the left of the legend bar. When the
 * legend bar is short of room ([LegendLeadingMode.Compact]) it shows only its icon, and its label
 * while the cursor is on it.
 */
@Composable
private fun FooterLink(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val palette = LocalMimirPalette.current
    val mode = LocalLegendLeadingMode.current
    var focused by remember { mutableStateOf(false) }
    if (mode == LegendLeadingMode.Probe) {
        // Only measured, never shown or focused: the link's natural size with its label.
        Row(
            modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
        return
    }
    val showLabel = mode == LegendLeadingMode.Full || focused
    val labelColor = if (enabled) palette.text else palette.textMuted.copy(alpha = 0.5f)
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(50))
            .focusRing()
            .onFocusChanged { focused = it.hasFocus }
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, contentDescription = if (showLabel) null else label, tint = if (enabled) palette.textMuted else labelColor, modifier = Modifier.size(20.dp))
        if (showLabel) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = labelColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
