package pup.app.mimir.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import pup.app.mimir.R
import pup.app.mimir.domain.ConverterTool
import pup.app.mimir.domain.ToolMode
import java.text.Collator

internal enum class AppSection {
    Home,
    Switch,
    EsDeSystems,
    Zipper,
    Organizer,
    Library,
    ChdMan,
    Rvz,
    Zcci,
    Nsz,
    NspNsz,
    XciXcz,
    XczXci,
    Xiso,
    Vita,
    Ps4,
    Patcher,
    Stats,
    Licenses,
}

internal data class ToolEntry(
    @StringRes val goal: Int,
    @StringRes val toolName: Int,
    @StringRes val description: Int,
    val mode: ToolMode,
    val section: AppSection,
    val converter: ConverterTool? = null,
    val art: ToolArt,
    val ink: ToolInk,
    /** Formats the tool reads and writes, shown untranslated in the info panel. */
    val reads: String,
    val writes: String,
)

internal val utilities = listOf(
    ToolEntry(
        R.string.goal_fix_multidisc, R.string.tool_multidisc, R.string.tool_multidisc_description,
        ToolMode.MultiDiscOrganizer, AppSection.Organizer, art = ToolArt.DiscStack,
        ink = ToolInk(Color(0xFFFF8A3D), Color(0xFFC2520F)), reads = ".cue  .chd  .iso", writes = ".m3u + folders",
    ),
    ToolEntry(
        R.string.goal_organise_library, R.string.tool_rom_organiser, R.string.tool_rom_organiser_description,
        ToolMode.VitaAppIds, AppSection.Library, art = ToolArt.VerifiedFolder,
        ink = ToolInk(Color(0xFF34D399), Color(0xFF087A53)), reads = "ROMs + DATs", writes = "Names + folders",
    ),
    ToolEntry(
        R.string.goal_create_vita_shortcuts, R.string.tool_vita_shortcuts, R.string.tool_vita_shortcuts_description,
        ToolMode.VitaAppIds, AppSection.Vita, art = ToolArt.VitaCard,
        ink = ToolInk(Color(0xFF5B95FF), Color(0xFF2558D0)), reads = "Title IDs", writes = ".psvita  .dpt",
    ),
    ToolEntry(
        R.string.goal_create_ps4_shortcuts, R.string.tool_ps4_shortcuts, R.string.tool_ps4_shortcuts_description,
        ToolMode.VitaAppIds, AppSection.Ps4, art = ToolArt.GameCase,
        ink = ToolInk(Color(0xFF5B95FF), Color(0xFF2558D0)), reads = "CUSA IDs", writes = ".dpt",
    ),
    ToolEntry(
        R.string.goal_setup_esde, R.string.tool_esde_systems, R.string.tool_esde_systems_description,
        ToolMode.EsDeSystems, AppSection.EsDeSystems, art = ToolArt.Folders,
        ink = ToolInk(Color(0xFF34D399), Color(0xFF087A53)), reads = "es_systems.xml", writes = "custom_systems",
    ),
    ToolEntry(
        R.string.goal_convert_switch_packages, R.string.tool_nsz_to_nsp, R.string.tool_nsz_to_nsp_description,
        ToolMode.Converter, AppSection.Nsz, ConverterTool.NszNsp, art = ToolArt.SwitchCart,
        ink = ToolInk(Color(0xFFFF5C93), Color(0xFFC81E5E)), reads = ".nsz", writes = ".nsp",
    ),
    ToolEntry(
        R.string.goal_convert_switch_packages, R.string.tool_xci_to_xcz, R.string.tool_xci_to_xcz_description,
        ToolMode.Converter, AppSection.XciXcz, ConverterTool.XciXcz, art = ToolArt.SwitchCart,
        ink = ToolInk(Color(0xFFFF5C93), Color(0xFFC81E5E)), reads = ".xci", writes = ".xcz",
    ),
    ToolEntry(
        R.string.goal_convert_switch_packages, R.string.tool_xcz_to_xci, R.string.tool_xcz_to_xci_description,
        ToolMode.Converter, AppSection.XczXci, ConverterTool.XczXci, art = ToolArt.SwitchCart,
        ink = ToolInk(Color(0xFFFF5C93), Color(0xFFC81E5E)), reads = ".xcz", writes = ".xci",
    ),
    ToolEntry(
        R.string.goal_patch_rom, R.string.tool_rom_patcher, R.string.tool_rom_patcher_description,
        ToolMode.RomPatcher, AppSection.Patcher, art = ToolArt.PatchedCart,
        ink = ToolInk(Color(0xFFE879F9), Color(0xFFA21CAF)), reads = "ROM + .ips  .ups  .bps", writes = "Patched copy",
    ),
)

internal val spaceSavers = listOf(
    ToolEntry(
        R.string.goal_compress_cartridge_roms, R.string.tool_romzipper, R.string.tool_romzipper_description,
        ToolMode.RomZipper, AppSection.Zipper, art = ToolArt.ZipCart,
        ink = ToolInk(Color(0xFFFFC93C), Color(0xFF9A6B00)), reads = ".gba  .sfc  .nes …", writes = ".zip  .7z",
    ),
    ToolEntry(
        R.string.goal_compress_disc_images, R.string.tool_chdman, R.string.tool_chdman_description,
        ToolMode.Converter, AppSection.ChdMan, ConverterTool.Chd, art = ToolArt.PackedDisc,
        ink = ToolInk(Color(0xFF2DD4E6), Color(0xFF0B7F8E)), reads = ".cue  .gdi  .iso", writes = ".chd",
    ),
    ToolEntry(
        R.string.goal_shrink_gamecube_wii, R.string.tool_dolphin_rvz, R.string.tool_dolphin_rvz_description,
        ToolMode.Converter, AppSection.Rvz, ConverterTool.DolphinRvz, art = ToolArt.MiniDisc,
        ink = ToolInk(Color(0xFFB197FC), Color(0xFF6A47D6)), reads = ".iso", writes = ".rvz",
    ),
    ToolEntry(
        R.string.goal_shrink_3ds, R.string.tool_azahar_zcci, R.string.tool_azahar_zcci_description,
        ToolMode.Converter, AppSection.Zcci, ConverterTool.AzaharZcci, art = ToolArt.HandheldCart,
        ink = ToolInk(Color(0xFFB5E853), Color(0xFF55800B)), reads = ".3ds  .cci", writes = ".zcci",
    ),
    ToolEntry(
        R.string.goal_shrink_xbox, R.string.tool_xbox_xiso, R.string.tool_xbox_xiso_description,
        ToolMode.Converter, AppSection.Xiso, ConverterTool.XboxXiso, art = ToolArt.TrimmedDisc,
        ink = ToolInk(Color(0xFF4ADE80), Color(0xFF13803B)), reads = "Redump .iso", writes = "XISO .iso",
    ),
    ToolEntry(
        R.string.goal_shrink_switch, R.string.tool_nsp_to_nsz, R.string.tool_nsp_to_nsz_description,
        ToolMode.Converter, AppSection.NspNsz, ConverterTool.NspNsz, art = ToolArt.PressedSwitchCart,
        ink = ToolInk(Color(0xFFFF6B6B), Color(0xFFC53030)), reads = ".nsp", writes = ".nsz",
    ),
)

internal val switchTools = (utilities + spaceSavers).filter { it.converter?.needsProdKeys == true }
internal val switchEntry = ToolEntry(
    R.string.goal_convert_switch_packages, R.string.tool_switch, R.string.tool_switch_description,
    ToolMode.VitaAppIds, AppSection.Switch, art = ToolArt.SwitchCart,
    ink = ToolInk(Color(0xFFFF5C93), Color(0xFFC81E5E)), reads = ".nsp  .nsz  .xci  .xcz", writes = ".nsp  .nsz  .xci  .xcz",
)
internal val homeTools = (utilities + spaceSavers).filter { it.converter?.needsProdKeys != true } + switchEntry

/**
 * [tools] in alphabetical order of the names shown on screen, so the order follows the app
 * language. The collator applies that language's own rules: accents sort with their base letter in
 * French or German, Japanese kana sort in gojūon order, and Chinese sorts by pinyin (Simplified) or
 * stroke count (Traditional). Most tool names are product names that stay in Latin letters, so in
 * practice the order rarely changes between languages.
 */
@Composable
internal fun sortedByName(tools: List<ToolEntry>): List<ToolEntry> {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    return remember(tools, locale) {
        val collator = Collator.getInstance(locale)
        tools.sortedWith(compareBy(collator) { context.getString(it.toolName) })
    }
}

/** The tool shown in [section], or null for the home screen. */
internal fun toolFor(section: AppSection): ToolEntry? = (utilities + spaceSavers + switchEntry).firstOrNull { it.section == section }

/**
 * Blocks per slot row: room for the fuller slot, so blocks are the same size in both slots. The
 * shorter slot just ends early; it draws no empty placeholder blocks.
 */
private val SLOT_CELLS = maxOf(utilities.size, spaceSavers.size)

/** The home tools in the groups they appear under, by what you are trying to do. */
private val homeGroups: List<Pair<Int, Set<AppSection>>> = listOf(
    R.string.home_group_convert to setOf(AppSection.Zipper, AppSection.ChdMan, AppSection.Rvz, AppSection.Zcci, AppSection.Xiso, AppSection.Switch),
    R.string.home_group_organise to setOf(AppSection.Library, AppSection.Organizer, AppSection.EsDeSystems),
    R.string.home_group_create to setOf(AppSection.Vita, AppSection.Ps4, AppSection.Patcher),
)

/** [tools] split under their group headings. A list that is not the home list (Switch) stays one group, with no heading. */
private fun groupTools(tools: List<ToolEntry>): List<Pair<Int?, List<ToolEntry>>> {
    if (tools.none { tool -> homeGroups.any { tool.section in it.second } }) return listOf(null to tools)
    val grouped = homeGroups.map { (title, sections) -> title to tools.filter { it.section in sections } }.filter { it.second.isNotEmpty() }.toMutableList()
    val leftover = tools.filter { tool -> homeGroups.none { tool.section in it.second } }
    if (leftover.isNotEmpty()) grouped[grouped.lastIndex] = grouped.last().let { it.first to it.second + leftover }
    return grouped
}
private val SLOT_GAP = 14.dp
private val SLOT_INNER_GAP = 6.dp
private val BLOCK_LABEL_GAP = 4.dp
private val GRID_BLOCK_ART = 68.dp
private val FORMAT_LABEL_MIN = 64.dp

/**
 * Home as a memory card manager: two slots of save blocks on the left, and on the right the info
 * panel for whichever block the cursor rests on. About Mimir lives in the footer, not on the card.
 * With [listView] the slots show their tools as full-width rows instead of a grid of blocks.
 */
@Composable
internal fun HomeScreen(
    contentFocus: FocusRequester,
    returnSection: AppSection?,
    returnFocus: FocusRequester,
    onOpen: (ToolEntry) -> Unit,
    modifier: Modifier = Modifier,
    listView: Boolean = false,
    availableTools: List<ToolEntry> = homeTools,
) {
    var focusedSection by rememberSaveable { mutableStateOf<AppSection?>(null) }
    val focusedTool = focusedSection?.let(::toolFor)
    // Switching view swaps every block for a row, and the block that held focus goes with it. With a
    // controller, put the cursor back on the same tool in the new layout so it isn't lost.
    val viewFocus = remember { FocusRequester() }
    val inputModeManager = LocalInputModeManager.current
    var shownView by remember { mutableStateOf(listView) }
    LaunchedEffect(listView) {
        if (shownView == listView) return@LaunchedEffect
        shownView = listView
        if (inputModeManager.inputMode != InputMode.Keyboard) return@LaunchedEffect
        if (focusedSection != null) viewFocus.requestFocus() else contentFocus.requestFocus()
    }
    // Which block or row answers which focus request: the one you came back from, and the one the
    // cursor is on now.
    val focusFor: (AppSection) -> Modifier = { section ->
        Modifier
            .then(if (section == returnSection) Modifier.focusRequester(returnFocus) else Modifier)
            .then(if (section == focusedSection) Modifier.focusRequester(viewFocus) else Modifier)
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val wide = maxWidth >= 600.dp
        val slots: @Composable (Modifier, Dp) -> Unit = { slotModifier, cellMax ->
            Column(
                modifier = slotModifier
                    .focusRequester(contentFocus)
                    .focusGroup(),
                verticalArrangement = Arrangement.spacedBy(SLOT_GAP),
            ) {
                groupTools(availableTools).forEach { (titleRes, tools) ->
                    val title = titleRes?.let { stringResource(it) }.orEmpty()
                    if (listView) {
                        ToolListSlot(
                            title = title,
                            tools = tools,
                            focusFor = focusFor,
                            focusedSection = focusedSection,
                            onFocus = { focusedSection = it },
                            onOpen = onOpen,
                        )
                    } else {
                        MemorySlot(
                            title = title,
                            tools = tools,
                            cellMax = cellMax,
                            focusFor = focusFor,
                            focusedSection = focusedSection,
                            onFocus = { focusedSection = it },
                            onOpen = onOpen,
                        )
                    }
                }
            }
        }
        val info: @Composable (Modifier) -> Unit = { infoModifier ->
            if (focusedTool != null) {
                ToolInfoPanel(focusedTool, infoModifier, fillHeight = wide)
            } else {
                WelcomePanel(infoModifier)
            }
        }
        if (wide) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Box(
                    Modifier
                        .weight(0.6f)
                        .fillMaxHeight(),
                ) {
                    // Groups scroll, so cells keep a comfortable size instead of shrinking to fit one screen.
                    slots(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), GRID_BLOCK_ART)
                }
                info(
                    Modifier
                        .weight(0.4f)
                        .fillMaxHeight(),
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                slots(Modifier.fillMaxWidth(), GRID_BLOCK_ART)
                info(Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun MemorySlot(
    title: String,
    tools: List<ToolEntry>,
    cellMax: Dp,
    focusFor: (AppSection) -> Modifier,
    focusedSection: AppSection?,
    onFocus: (AppSection) -> Unit,
    onOpen: (ToolEntry) -> Unit,
) {
    val palette = LocalMimirPalette.current
    val sorted = sortedByName(tools)
    Column(verticalArrangement = Arrangement.spacedBy(SLOT_INNER_GAP)) {
        if (title.isNotBlank()) GroupHeader(title)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val gap = 10.dp
            // Each block owns an equal share of the row, so its name has the full column even when the
            // art is kept small to fit the screen height.
            // As many columns as fit the art plus a little room for the name, but never fewer than three.
            val columns = ((maxWidth + gap) / (cellMax + 14.dp + gap)).toInt().coerceIn(3, 6)
            val column = (maxWidth - gap * (columns - 1)) / columns
            val art = minOf(column, cellMax)
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                sorted.chunked(columns).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                        row.forEach { tool ->
                            SaveBlock(
                                tool = tool, width = column, artSize = art,
                                selected = focusedSection == tool.section,
                                modifier = focusFor(tool.section),
                                onFocus = { onFocus(tool.section) },
                                onClick = { onOpen(tool) },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** A group's heading, in the label style that sits above its tools. */
@Composable
private fun GroupHeader(title: String) {
    val palette = LocalMimirPalette.current
    FittedText(title, style = MaterialTheme.typography.titleMedium, color = palette.textMuted, minScale = 0.75f, modifier = Modifier.padding(top = 6.dp))
}

/** A slot in list view: its title, then one full-width row per tool, so D-pad up and down walks them. */
@Composable
private fun ToolListSlot(
    title: String,
    tools: List<ToolEntry>,
    focusFor: (AppSection) -> Modifier,
    focusedSection: AppSection?,
    onFocus: (AppSection) -> Unit,
    onOpen: (ToolEntry) -> Unit,
) {
    val palette = LocalMimirPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(SLOT_INNER_GAP)) {
        if (title.isNotBlank()) GroupHeader(title)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            sortedByName(tools).forEach { tool ->
                ToolRow(
                    tool = tool,
                    selected = focusedSection == tool.section,
                    modifier = focusFor(tool.section),
                    onFocus = { onFocus(tool.section) },
                    onClick = { onOpen(tool) },
                )
            }
        }
    }
}

/**
 * One tool as a list row: its drawn object, its name and goal, and the format it writes. Focus is
 * shown the same way as on a save block, by the ink fill and a thicker border.
 */
@Composable
private fun ToolRow(
    tool: ToolEntry,
    selected: Boolean,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMimirPalette.current
    val ink = tool.ink.resolve(palette)
    var focused by remember { mutableStateOf(false) }
    val name = stringResource(tool.toolName)
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(shape)
            .background(if (focused) ink.copy(alpha = 0.16f) else palette.panel)
            .border(
                width = if (focused) 3.dp else 1.dp,
                color = when {
                    focused -> ink
                    selected -> ink.copy(alpha = 0.6f)
                    else -> palette.edge.copy(alpha = 0.22f)
                },
                shape = shape,
            )
            .onFocusChanged {
                focused = it.hasFocus
                if (it.hasFocus) onFocus()
            }
            .clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClickLabel = stringResource(R.string.open_tool, name),
                onClick = onClick,
            )
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SaveBlockArt(tool.art, ink, hole = palette.panel, modifier = Modifier.size(40.dp), turning = focused)
        Column(Modifier.weight(1f)) {
            Text(
                name,
                style = MaterialTheme.typography.titleMedium,
                color = palette.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                stringResource(tool.goal),
                style = MaterialTheme.typography.bodySmall,
                color = palette.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(tool.writes, style = MaterialTheme.typography.labelLarge, color = ink, maxLines = 1)
    }
}

/** One tool on the memory card: its drawn object in a slot cell, its name beneath. */
@Composable
private fun SaveBlock(
    tool: ToolEntry,
    width: Dp,
    artSize: Dp,
    selected: Boolean,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMimirPalette.current
    val ink = tool.ink.resolve(palette)
    var focused by remember { mutableStateOf(false) }
    val name = stringResource(tool.toolName)
    BlockCell(
        width = width,
        artSize = artSize,
        label = name,
        ink = ink,
        focused = focused,
        selected = selected,
        modifier = modifier.focusLift { hasFocus ->
            focused = hasFocus
            if (hasFocus) onFocus()
        },
        onClick = onClick,
        contentDescription = stringResource(R.string.open_tool, name),
    ) {
        SaveBlockArt(tool.art, ink, hole = palette.panel, modifier = Modifier.fillMaxSize(), turning = focused)
    }
}

@Composable
private fun BlockCell(
    width: Dp,
    artSize: Dp,
    label: String,
    ink: Color,
    focused: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    art: @Composable () -> Unit,
) {
    val palette = LocalMimirPalette.current
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = modifier
            .width(width)
            .clip(shape)
            .clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClickLabel = contentDescription,
                onClick = onClick,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(BLOCK_LABEL_GAP),
    ) {
        Box(
            modifier = Modifier
                .size(artSize)
                .clip(shape)
                .background(if (focused) ink.copy(alpha = 0.16f) else palette.panel)
                .border(
                    width = if (focused) 3.dp else 1.dp,
                    color = when {
                        focused -> ink
                        selected -> ink.copy(alpha = 0.6f)
                        else -> palette.edge.copy(alpha = 0.22f)
                    },
                    shape = shape,
                )
                .padding(6.dp),
            contentAlignment = Alignment.Center,
        ) { art() }
        FittedText(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = if (focused) palette.text else palette.textMuted,
            textAlign = TextAlign.Center,
            maxLines = 2,
            minLines = 2,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp),
        )
    }
}

@Composable
private fun ToolInfoPanel(tool: ToolEntry, modifier: Modifier, fillHeight: Boolean) {
    val palette = LocalMimirPalette.current
    val ink = tool.ink.resolve(palette)
    ConsolePanel(modifier, accent = ink, contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SaveBlockArt(tool.art, ink, hole = palette.panel, modifier = Modifier.size(52.dp))
            FittedText(
                stringResource(tool.toolName),
                style = MaterialTheme.typography.headlineLarge,
                color = palette.text,
                maxLines = 2,
                minScale = 0.6f,
                modifier = Modifier.weight(1f),
            )
        }
        Text(stringResource(tool.description), style = MaterialTheme.typography.bodyMedium, color = palette.textMuted)
        PanelRule()
        // Both labels share one width, wide enough for the longer translation, so the values line up.
        val readsLabel = stringResource(R.string.info_reads)
        val writesLabel = stringResource(R.string.info_writes)
        val labelStyle = MaterialTheme.typography.labelLarge
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val labelWidth = remember(readsLabel, writesLabel, labelStyle, density) {
            val widest = maxOf(
                measurer.measure(readsLabel, labelStyle, softWrap = false).size.width,
                measurer.measure(writesLabel, labelStyle, softWrap = false).size.width,
            )
            maxOf(FORMAT_LABEL_MIN, with(density) { widest.toDp() })
        }
        FormatRow(readsLabel, tool.reads, palette.text, labelWidth)
        FormatRow(writesLabel, tool.writes, ink, labelWidth)
        if (fillHeight) Spacer(Modifier.weight(1f))
        // The enter prompt: what pressing A on this block will do.
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ButtonGlyph("A", color = ink, size = 26.dp)
            Text(stringResource(tool.goal), style = MaterialTheme.typography.titleMedium, color = ink)
        }
    }
}

@Composable
private fun FormatRow(label: String, value: String, valueColor: Color, labelWidth: Dp) {
    val palette = LocalMimirPalette.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = palette.textMuted, maxLines = 1, modifier = Modifier.width(labelWidth))
        Text(value, style = MaterialTheme.typography.titleMedium, color = valueColor)
    }
}

/** What the info panel shows before any block has focus, as on a touch launch. */
@Composable
private fun WelcomePanel(modifier: Modifier) {
    val palette = LocalMimirPalette.current
    ConsolePanel(modifier, contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MimirMark(Modifier.size(56.dp))
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.displaySmall, color = palette.text)
        Text(stringResource(R.string.home_prompt), style = MaterialTheme.typography.bodyLarge, color = palette.textMuted)
    }
}

internal const val YOUTUBE_CHANNEL_URL = "https://youtube.com/@ItsRetroPup"
internal const val KOFI_URL = "https://ko-fi.com/retropup84752"
internal const val BUY_ME_A_COFFEE_URL = "https://buymeacoffee.com/retropupz"
