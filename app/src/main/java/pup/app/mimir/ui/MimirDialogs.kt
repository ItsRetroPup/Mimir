package pup.app.mimir.ui

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material.icons.outlined.Subscriptions
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.Coffee
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import pup.app.mimir.R
import pup.app.mimir.domain.ConverterTool
import pup.app.mimir.domain.RomArchiveFormat
import pup.app.mimir.domain.ToolMode
import pup.app.mimir.domain.VitaApp
import pup.app.mimir.domain.VitaShortcutFormat

/** Confirms applying the selected preview changes; [onConfirm] receives the CHD delete-originals choice. */
@Composable
internal fun ApplyConfirmationDialog(
    mode: ToolMode,
    converterTool: ConverterTool,
    archiveFormat: RomArchiveFormat,
    changeCount: Int,
    existingOutputCount: Int,
    deleteOriginalFiles: Boolean,
    offersPs2Dvd: Boolean,
    ps2UseDvd: Boolean,
    enabled: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (deleteOriginalFiles: Boolean, ps2UseDvd: Boolean) -> Unit,
) {
    val palette = LocalMimirPalette.current
    val isConversion = mode == ToolMode.Converter
    val offersDeleteOriginals = isConversion && converterTool.canDeleteOriginals
    var deleteOriginals by rememberSaveable { mutableStateOf(deleteOriginalFiles) }
    var useDvd by rememberSaveable { mutableStateOf(ps2UseDvd) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(stringResource(if (isConversion) R.string.apply_title_convert else R.string.apply_title_changes))
        },
        text = {
            // Both switches can show at once, so the body scrolls on the Thor's short screen.
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    when {
                        mode == ToolMode.RomZipper ->
                            pluralStringResource(R.plurals.apply_body_archive, changeCount, changeCount, archiveFormat.displayName)
                        !isConversion -> pluralStringResource(R.plurals.apply_body_changes, changeCount, changeCount)
                        converterTool.replacesSource -> pluralStringResource(R.plurals.apply_body_replace_xiso, changeCount, changeCount)
                        else -> listOfNotNull(
                            pluralStringResource(R.plurals.apply_body_convert, changeCount, changeCount, converterTool.outputExtension),
                            pluralStringResource(R.plurals.apply_body_overwrite, existingOutputCount, existingOutputCount)
                                .takeIf { existingOutputCount > 0 },
                            stringResource(R.string.apply_body_cannot_undo),
                        ).joinToString(" ")
                    }
                )
                if (isConversion || mode == ToolMode.RomZipper) {
                    Text("Temporary and output storage are checked before starting and before each conversion. Some storage providers do not report free space; those destinations cannot be checked in advance.", style = MaterialTheme.typography.bodySmall)
                }
                if (offersPs2Dvd) {
                    DialogSwitchRow(
                        title = stringResource(R.string.chd_ps2_use_dvd),
                        detail = stringResource(R.string.chd_ps2_use_dvd_detail),
                        checked = useDvd,
                        onCheckedChange = { useDvd = it },
                    )
                }
                if (offersDeleteOriginals) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.apply_delete_originals), style = MaterialTheme.typography.bodyLarge)
                            Text(
                                stringResource(
                                    if (converterTool == ConverterTool.Chd) {
                                        R.string.apply_delete_originals_detail
                                    } else {
                                        R.string.apply_delete_originals_detail_single
                                    },
                                    converterTool.sourceExtensions.sorted().joinToString(" / ") { ".$it" },
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                            )
                        }
                        Switch(checked = deleteOriginals, onCheckedChange = { deleteOriginals = it })
                    }
                }
            }
        },
        confirmButton = {
            InkButton(
                onClick = { onConfirm(deleteOriginals, useDvd) },
                enabled = enabled && changeCount > 0,
                containerColor = palette.caution,
                contentColor = palette.onCaution,
            ) {
                Text(stringResource(if (isConversion) R.string.action_start_conversions else R.string.action_apply_changes))
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss, modifier = Modifier.focusRing()) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

@Composable
internal fun EsDeInstallDialog(
    systemCount: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.esde_install_title)) },
        text = { Text(pluralStringResource(R.plurals.esde_install_body, systemCount, systemCount)) },
        confirmButton = {
            InkButton(onClick = onConfirm) { Text(stringResource(R.string.action_install_systems)) }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss, modifier = Modifier.focusRing()) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

/** A labelled switch inside a confirmation dialog. */
@Composable
private fun DialogSwitchRow(title: String, detail: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/** Confirms wiping every tool's Stats totals; the amber button marks it as permanent. */
@Composable
internal fun ResetStatsDialog(onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.stats_reset_title)) },
        text = { Text(stringResource(R.string.stats_reset_body)) },
        confirmButton = {
            InkButton(
                onClick = onConfirm,
                containerColor = LocalMimirPalette.current.caution,
                contentColor = LocalMimirPalette.current.onCaution,
            ) { Text(stringResource(R.string.action_reset_stats)) }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss, modifier = Modifier.focusRing()) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

@Composable
internal fun VitaShortcutAddDialog(
    app: VitaApp,
    format: VitaShortcutFormat,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.vita_add_title)) },
        text = { Text(stringResource(R.string.vita_add_body, format.extension, app.title, app.titleId)) },
        confirmButton = {
            InkButton(onClick = onConfirm) { Text(stringResource(R.string.action_create_shortcut)) }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss, modifier = Modifier.focusRing()) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

@Composable
internal fun VitaShortcutRemoveDialog(
    app: VitaApp,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.vita_remove_title)) },
        text = { Text(stringResource(R.string.vita_remove_body, app.title, app.titleId)) },
        confirmButton = {
            InkButton(
                onClick = onConfirm,
                containerColor = LocalMimirPalette.current.caution,
                contentColor = LocalMimirPalette.current.onCaution,
            ) { Text(stringResource(R.string.action_remove_shortcut)) }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss, modifier = Modifier.focusRing()) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

/** Confirms writing a patched copy; the button turns amber only when it replaces an existing file. */
@Composable
internal fun RomPatchDialog(
    romName: String,
    patchName: String,
    outputName: String,
    folderLabel: String,
    replacesExisting: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val palette = LocalMimirPalette.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.patch_confirm_title)) },
        text = {
            Text(
                listOfNotNull(
                    stringResource(R.string.patch_confirm_body_in, patchName, romName, outputName, folderLabel),
                    stringResource(R.string.patch_confirm_replace, outputName).takeIf { replacesExisting },
                ).joinToString(" "),
            )
        },
        confirmButton = {
            if (replacesExisting) {
                InkButton(onClick = onConfirm, containerColor = palette.caution, contentColor = palette.onCaution) {
                    Text(stringResource(R.string.action_patch_rom))
                }
            } else {
                InkButton(onClick = onConfirm) { Text(stringResource(R.string.action_patch_rom)) }
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss, modifier = Modifier.focusRing()) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

/** About Mimir, opened from the footer link on home: who makes it and how to support it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AboutDialog(onOpenUrl: (String) -> Unit, onDismiss: () -> Unit) {
    val palette = LocalMimirPalette.current
    val context = LocalContext.current
    // The installed version name, such as 1.2.0, read from the app's own package.
    val versionName = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.about_mimir)) },
        text = {
            // The Thor's screen is short: links wrap side by side, and the body scrolls if it must.
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                versionName?.let {
                    Text(stringResource(R.string.about_version, it), style = MaterialTheme.typography.titleSmall, color = palette.text)
                }
                Text(stringResource(R.string.support_body), style = MaterialTheme.typography.bodyMedium, color = palette.textMuted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    SupportLink("YouTube", Icons.Outlined.Subscriptions) { onOpenUrl(YOUTUBE_CHANNEL_URL) }
                    SupportLink("Ko-fi", Icons.Outlined.Favorite) { onOpenUrl(KOFI_URL) }
                    SupportLink("Buy Me a Coffee", Icons.Outlined.Coffee) { onOpenUrl(BUY_ME_A_COFFEE_URL) }
                }
                Text(stringResource(R.string.home_footer), style = MaterialTheme.typography.labelMedium, color = palette.textMuted)
            }
        },
        confirmButton = {
            OutlinedButton(onClick = onDismiss, modifier = Modifier.focusRing()) { Text(stringResource(R.string.action_close)) }
        },
    )
}

@Composable
private fun SupportLink(label: String, icon: ImageVector, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        modifier = Modifier.focusRing(),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
    ) {
        Icon(imageVector = icon, contentDescription = null)
        Spacer(Modifier.size(10.dp))
        Text(label, maxLines = 1, style = MaterialTheme.typography.labelLarge)
    }
}

/** Picks Mimir's language, opened from the footer link on home. Each language is named in itself. */
@Composable
internal fun LanguageDialog(onDismiss: () -> Unit) {
    val chosen = chosenLanguageTag()
    // A stored tag outside the list (from an older build or system settings) counts as "system".
    val selected = chosen?.takeIf { tag -> appLanguages.any { it.tag.equals(tag, ignoreCase = true) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.language)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                LanguageOption(stringResource(R.string.language_system), selected == null) {
                    onDismiss()
                    if (chosen != null) chooseLanguage(null)
                }
                appLanguages.forEach { language ->
                    val isSelected = language.tag.equals(selected, ignoreCase = true)
                    LanguageOption(language.nativeName, isSelected) {
                        onDismiss()
                        if (!isSelected) chooseLanguage(language.tag)
                    }
                }
            }
        },
        confirmButton = {
            OutlinedButton(onClick = onDismiss, modifier = Modifier.focusRing()) { Text(stringResource(R.string.action_close)) }
        },
    )
}

@Composable
private fun LanguageOption(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .focusRing(RoundedCornerShape(12.dp))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}
