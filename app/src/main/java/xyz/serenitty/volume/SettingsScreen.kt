package xyz.serenitty.volume

import android.media.MediaRouter2
import android.os.Build
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private enum class SettingsTab(@StringRes val label: Int, @DrawableRes val icon: Int) {
    CONTROLS(R.string.settings_controls, R.drawable.settings_controls),
    FLOATING(R.string.settings_floating, R.drawable.ic_floating),
    LOOK(R.string.settings_look, R.drawable.settings_look),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsScreen(
    config: VolumeConfig,
    volume: VolumeController,
    setup: SetupState,
    preview: VolumeConfig?,
    @StringRes status: Int?,
    busy: Boolean,
    onStatusShown: (Int) -> Unit,
    onConfigChange: (VolumeConfig) -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
    onRestore: () -> Unit,
    onCancelRestore: () -> Unit,
) {
    val snackbar = remember { SnackbarHostState() }
    val message = status?.let { stringResource(it) }
    LaunchedEffect(status) {
        if (status != null && message != null) {
            snackbar.showSnackbar(message)
            // A message that ran its course must not come back after a rotation.
            onStatusShown(status)
        }
    }
    var tab by rememberSaveable { mutableStateOf(SettingsTab.CONTROLS) }
    val colors = MaterialTheme.colorScheme
    // Tablets and landscape phones get a side rail; the bottom bar would take too much of a short window.
    val wide = windowSize().first >= 600.dp
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(stringResource(R.string.app_name), Modifier.semantics { heading() }, fontWeight = FontWeight.Medium)
                },
                actions = { BackupMenu(busy, onExport, onImport) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.surface),
            )
        },
        bottomBar = {
            if (!wide) {
                NavigationBar {
                    for (entry in SettingsTab.entries) {
                        NavigationBarItem(
                            selected = entry == tab,
                            onClick = { tab = entry },
                            icon = { Icon(painterResource(entry.icon), contentDescription = null) },
                            label = { Text(stringResource(entry.label)) },
                            // The accent marks the current tab's icon; a second accent color would compete with it.
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = colors.primary,
                                selectedTextColor = colors.onSurface,
                                indicatorColor = colors.surfaceContainerHighest,
                            ),
                        )
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = colors.surface,
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { padding ->
        Row(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
            if (wide) {
                NavigationRail(containerColor = colors.surface, windowInsets = WindowInsets(0)) {
                    for (entry in SettingsTab.entries) {
                        NavigationRailItem(
                            selected = entry == tab,
                            onClick = { tab = entry },
                            icon = { Icon(painterResource(entry.icon), contentDescription = null) },
                            label = { Text(stringResource(entry.label)) },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = colors.primary,
                                selectedTextColor = colors.onSurface,
                                indicatorColor = colors.surfaceContainerHighest,
                            ),
                        )
                    }
                }
            }
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
                when (tab) {
                    SettingsTab.CONTROLS -> ControlsTab(config, volume, setup)
                    SettingsTab.FLOATING -> TabColumn {
                        FloatingCard(setup)
                        StartCard(setup)
                        FloatingChoices(config, onConfigChange)
                    }
                    SettingsTab.LOOK -> TabColumn { LookCards(config, onConfigChange) }
                }
            }
        }
    }
    if (preview != null) BackupDialog(preview, onRestore, onCancelRestore)
}

/** The window's width and height in dp. */
@Composable
private fun windowSize(): Pair<Dp, Dp> {
    val size = LocalWindowInfo.current.containerSize
    return with(LocalDensity.current) { size.width.toDp() to size.height.toDp() }
}

@Composable
private fun BackupMenu(busy: Boolean, onExport: () -> Unit, onImport: () -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(painterResource(R.drawable.settings_more), stringResource(R.string.settings_more))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.settings_backup_export)) },
                enabled = !busy,
                onClick = {
                    open = false
                    onExport()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.settings_backup_import)) },
                enabled = !busy,
                onClick = {
                    open = false
                    onImport()
                },
            )
        }
    }
}

/** One tab's cards in a scrolling column no wider than a phone. */
@Composable
internal fun TabColumn(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.widthIn(max = 600.dp).fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
private fun ControlsTab(config: VolumeConfig, volume: VolumeController, setup: SetupState) {
    // The pill stays put so dragging it never fights the list's scroll, unless the window is too short to
    // spare the room; inside the list the pill still takes drags along its own axis.
    val pinned = windowSize().second >= 480.dp
    Column(Modifier.widthIn(max = 600.dp).fillMaxSize()) {
        if (pinned) {
            HeroCard(config, volume, Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp))
        }
        TabColumn {
            if (!pinned) HeroCard(config, volume)
            ControlCards(setup)
            LimitCard(volume, setup)
        }
    }
}

/** The live pill with its level and output. Only this card follows the level, so a drag recomposes nothing else. */
@Composable
private fun HeroCard(config: VolumeConfig, volume: VolumeController, modifier: Modifier = Modifier) {
    val level = volume.level
    val percentage = config.percentage(level, LocalConfiguration.current)
    val readout = MaterialTheme.typography.displayMedium
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        if (config.horizontal) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    LevelReadout(level, percentage, readout)
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { OutputChip(level.output.name) }
                }
                VolumePill(volume, percentage, horizontal = true, Modifier.fillMaxWidth().height(64.dp))
            }
        } else {
            Row(
                Modifier.padding(20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                VolumePill(
                    volume, percentage, horizontal = false,
                    Modifier.size(88.dp, if (windowSize().second < 720.dp) 160.dp else 200.dp),
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    LevelReadout(level, percentage, readout)
                    OutputChip(level.output.name)
                }
            }
        }
    }
}

/**
 * The level as a large number: the percentage when shown, otherwise Android's own steps. It shrinks to stay
 * on one line in a narrow window or with large text. Screen readers get the same value from the pill, so this
 * text stays out of their way.
 */
@Composable
internal fun LevelReadout(level: VolumeLevel, percentage: String?, style: TextStyle, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    if (level.max <= level.min) {
        Text(
            stringResource(R.string.panel_volume_fixed),
            modifier = modifier,
            style = MaterialTheme.typography.bodyLarge,
            color = colors.onSurfaceVariant,
        )
    } else {
        BasicText(
            percentage ?: stringResource(R.string.panel_level_display, level.current, level.max),
            modifier = modifier.clearAndSetSemantics {},
            style = style.copy(
                color = LocalContentColor.current, fontWeight = FontWeight.Light, fontFeatureSettings = "tnum",
            ),
            maxLines = 1,
            softWrap = false,
            autoSize = TextAutoSize.StepBased(minFontSize = 20.sp, maxFontSize = style.fontSize),
        )
    }
}

/** Where media plays, such as "Phone speaker". From Android 14 a tap opens Android's own output switcher. */
@Composable
internal fun OutputChip(name: String, modifier: Modifier = Modifier, canSwitch: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val switches = canSwitch && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
    val tap = if (switches) {
        Modifier.minimumInteractiveComponentSize().clip(CircleShape).clickable(
            onClickLabel = stringResource(R.string.output_switch), role = Role.Button,
        ) {
            if (!context.isUnlocked()) return@clickable
            val opened = try {
                MediaRouter2.getInstance(context).showSystemOutputSwitcher()
            } catch (_: SecurityException) {
                false
            }
            if (!opened) Toast.makeText(context, R.string.output_unavailable, Toast.LENGTH_SHORT).show()
        }
    } else Modifier
    Surface(modifier.then(tap), shape = CircleShape, color = colors.surfaceContainerHighest, contentColor = colors.onSurfaceVariant) {
        Row(
            Modifier.heightIn(min = 32.dp).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(painterResource(R.drawable.ic_volume), contentDescription = null, modifier = Modifier.size(16.dp))
            Text(
                name, Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (switches) Icon(painterResource(R.drawable.panel_expand), contentDescription = null, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun FloatingChoices(config: VolumeConfig, onConfigChange: (VolumeConfig) -> Unit) {
    ChoiceCard(
        label = R.string.settings_floating_style,
        caption = R.string.settings_floating_style_description,
        options = FloatingStyle.entries,
        value = config.floatingStyle,
        optionLabel = FloatingStyle::label,
        onSelect = { onConfigChange(config.copy(floatingStyle = it)) },
    )
    ChoiceCard(
        label = R.string.settings_floating_edge,
        caption = R.string.settings_floating_edge_description,
        options = FloatingEdge.entries,
        value = config.floatingEdge,
        optionLabel = FloatingEdge::label,
        onSelect = { onConfigChange(config.copy(floatingEdge = it)) },
    )
    if (config.floatingStyle == FloatingStyle.HANDLE) {
        SettingsCard {
            CardTitle(R.string.settings_floating_handle)
            ChipsLabel(R.string.settings_handle_size)
            ChoiceChips(HandleSize.entries, config.handleSize, HandleSize::label) { onConfigChange(config.copy(handleSize = it)) }
            ChipsLabel(R.string.settings_handle_opacity)
            ChoiceChips(HandleOpacity.entries, config.handleOpacity, HandleOpacity::label) {
                onConfigChange(config.copy(handleOpacity = it))
            }
        }
    }
}

/** The limit for the output playing now; other outputs keep their own. */
@Composable
private fun LimitCard(volume: VolumeController, setup: SetupState) {
    val limits by remember(volume) { derivedStateOf { volume.level.limits } }
    for ((output, limit) in limits) {
        SettingsCard {
            CardTitle(R.string.settings_limit)
            CardCaption(stringResource(R.string.settings_limit_description, output.name))
            ChoiceChips(VolumeLimit.entries, limit, VolumeLimit::label) { setup.setVolumeLimit(output, it) }
        }
    }
}

@Composable
private fun LookCards(config: VolumeConfig, onConfigChange: (VolumeConfig) -> Unit) {
    ChoiceCard(
        label = R.string.settings_orientation,
        options = listOf(false, true),
        value = config.horizontal,
        optionLabel = ::orientationLabel,
        onSelect = { onConfigChange(config.copy(horizontal = it)) },
    )
    SettingsCard {
        CardTitle(R.string.settings_bar)
        CardCaption(R.string.settings_bar_description)
        BarSample(config.barLength, config.barThickness)
        ChipsLabel(R.string.settings_bar_length)
        ChoiceChips(BarLength.entries, config.barLength, BarLength::label) { onConfigChange(config.copy(barLength = it)) }
        ChipsLabel(R.string.settings_bar_thickness)
        ChoiceChips(BarThickness.entries, config.barThickness, BarThickness::label) {
            onConfigChange(config.copy(barThickness = it))
        }
    }
    PaletteCard(config, onSelect = { onConfigChange(config.copy(palette = it)) })
    val wallpaperSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    SwitchCard(
        label = R.string.settings_wallpaper,
        caption = if (wallpaperSupported) null else R.string.settings_wallpaper_unavailable,
        checked = config.dynamicAccents && wallpaperSupported,
        enabled = wallpaperSupported,
        onCheckedChange = { onConfigChange(config.copy(dynamicAccents = it)) },
    )
    SwitchCard(
        label = R.string.settings_show_percentage,
        checked = config.showPercentage,
        onCheckedChange = { onConfigChange(config.copy(showPercentage = it)) },
    )
}

/** A still picture of the bar at the chosen length and thickness. */
@Composable
private fun BarSample(length: BarLength, thickness: BarThickness) {
    val colors = MaterialTheme.colorScheme
    val painter = remember { PebblePainter() }
    val bounds = remember { android.graphics.RectF() }
    val density = LocalDensity.current.density
    val groove = colors.surface.toArgb()
    val fill = colors.primary.toArgb()
    Box(Modifier.fillMaxWidth().height(48.dp).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxWidth(length.fraction).height(thickness.trackDp.dp)) {
            bounds.set(0f, 0f, size.width, size.height)
            drawIntoCanvas {
                painter.draw(
                    it.nativeCanvas, bounds, 0.6f, horizontal = true, rtl = layoutDirection == LayoutDirection.Rtl,
                    density, groove, fill, lit = true,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PaletteCard(config: VolumeConfig, onSelect: (Palette) -> Unit) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val colors = MaterialTheme.colorScheme
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    SettingsCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CardTitle(R.string.settings_palette, Modifier.weight(1f))
            Text(
                stringResource(config.palette.label),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
        }
        // Five 48 dp swatches fit one row on phones; narrow windows and large display sizes wrap them.
        FlowRow(
            Modifier.fillMaxWidth().padding(top = 8.dp).selectableGroup(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (palette in Palette.entries) {
                // Swatches show each palette's own accent; wallpaper accents are a separate switch below.
                val swatch = remember(palette, dark) {
                    resolveVolumeColors(context, config.copy(palette = palette, dynamicAccents = false), dark)
                }
                val selected = palette == config.palette
                val name = stringResource(palette.label)
                Box(
                    Modifier.size(48.dp)
                        .clip(CircleShape)
                        .selectable(selected = selected, role = Role.RadioButton, onClick = { onSelect(palette) })
                        .semantics { contentDescription = name }
                        .then(if (selected) Modifier.border(2.dp, colors.primary, CircleShape) else Modifier)
                        .padding(6.dp)
                        .clip(CircleShape)
                        // The palette's background and its accent, split along the diagonal.
                        .drawBehind {
                            drawRect(swatch.surface)
                            val accent = Path().apply {
                                moveTo(if (rtl) 0f else size.width, 0f)
                                lineTo(size.width, size.height)
                                lineTo(0f, size.height)
                                close()
                            }
                            drawPath(accent, swatch.primary)
                        },
                )
            }
        }
    }
}

/** A soft tonal card for one setting or one control. */
@Composable
internal fun SettingsCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), content = content)
    }
}

@Composable
internal fun CardTitle(@StringRes label: Int, modifier: Modifier = Modifier) {
    Text(stringResource(label), modifier = modifier, style = MaterialTheme.typography.titleMedium)
}

@Composable
internal fun CardCaption(@StringRes caption: Int) = CardCaption(stringResource(caption))

@Composable
private fun CardCaption(caption: String) {
    Text(
        caption,
        modifier = Modifier.padding(top = 2.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Names a group of chips inside a card that holds more than one. */
@Composable
private fun ChipsLabel(@StringRes label: Int) {
    Text(
        stringResource(label),
        modifier = Modifier.padding(top = 12.dp),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** A card with a title, an optional caption and one row of choices. */
@Composable
internal fun <T> ChoiceCard(
    @StringRes label: Int,
    options: List<T>,
    value: T,
    optionLabel: (T) -> Int,
    @StringRes caption: Int? = null,
    onSelect: (T) -> Unit,
) {
    SettingsCard {
        CardTitle(label)
        if (caption != null) CardCaption(caption)
        ChoiceChips(options, value, optionLabel, onSelect)
    }
}

/** Filled chips, one tap each; they wrap when large text or a narrow window leaves no room for one row. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> ChoiceChips(options: List<T>, value: T, optionLabel: (T) -> Int, onSelect: (T) -> Unit) {
    val colors = MaterialTheme.colorScheme
    FlowRow(
        Modifier.fillMaxWidth().padding(top = 8.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (option in options) {
            val selected = option == value
            // The surface keeps a 48 dp touch target around the 40 dp chip.
            Surface(
                selected = selected,
                onClick = { onSelect(option) },
                modifier = Modifier.semantics { role = Role.RadioButton },
                shape = CircleShape,
                color = if (selected) colors.primary else colors.surfaceContainerHighest,
                contentColor = if (selected) colors.onPrimary else colors.onSurface,
            ) {
                Box(Modifier.heightIn(min = 40.dp).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(optionLabel(option)),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** A card that is one switch: tapping anywhere on it toggles. */
@Composable
internal fun SwitchCard(
    @StringRes label: Int,
    checked: Boolean,
    @StringRes caption: Int? = null,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = Modifier.fillMaxWidth().semantics { role = Role.Switch },
        enabled = enabled,
        shape = MaterialTheme.shapes.large,
        color = colors.surfaceContainer,
    ) {
        Row(
            Modifier.heightIn(min = 64.dp).padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(Modifier.weight(1f)) {
                CardTitle(label)
                if (caption != null) CardCaption(caption)
            }
            Switch(
                checked = checked,
                onCheckedChange = null,
                enabled = enabled,
                // No outline on the off state; the track's own tone sets it apart from the card.
                colors = SwitchDefaults.colors(
                    uncheckedBorderColor = colors.surfaceContainerHighest,
                    uncheckedTrackColor = colors.surfaceContainerHighest,
                    uncheckedThumbColor = colors.onSurfaceVariant,
                ),
            )
        }
    }
}

@Composable
private fun BackupDialog(preview: VolumeConfig, onRestore: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.settings_backup_review)) },
        text = {
            // Large text or a short window can push the lines past the dialog; they scroll instead.
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                fun onOff(value: Boolean) = if (value) R.string.settings_on else R.string.settings_off
                PreviewLine(R.string.settings_preview_orientation, orientationLabel(preview.horizontal))
                PreviewLine(R.string.settings_preview_bar_length, preview.barLength.label)
                PreviewLine(R.string.settings_preview_bar_thickness, preview.barThickness.label)
                PreviewLine(R.string.settings_preview_show_percentage, onOff(preview.showPercentage))
                PreviewLine(R.string.settings_preview_palette, preview.palette.label)
                PreviewLine(R.string.settings_preview_wallpaper, onOff(preview.dynamicAccents))
                PreviewLine(R.string.settings_preview_floating_style, preview.floatingStyle.label)
                PreviewLine(R.string.settings_preview_floating_edge, preview.floatingEdge.label)
                PreviewLine(R.string.settings_preview_handle_size, preview.handleSize.label)
                PreviewLine(R.string.settings_preview_handle_opacity, preview.handleOpacity.label)
            }
        },
        confirmButton = { TextButton(onClick = onRestore) { Text(stringResource(R.string.settings_backup_confirm)) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.settings_cancel)) } },
    )
}

@Composable
private fun PreviewLine(@StringRes line: Int, @StringRes value: Int) {
    Text(stringResource(line, stringResource(value)), style = MaterialTheme.typography.bodyMedium)
}

@StringRes
private fun orientationLabel(horizontal: Boolean): Int =
    if (horizontal) R.string.settings_horizontal else R.string.settings_vertical
