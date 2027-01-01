package ai.shyly.assistant.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ai.shyly.assistant.data.preferences.AssistantPrefs
import ai.shyly.assistant.data.preferences.LanguageMode
import ai.shyly.assistant.ui.components.GlassPanel
import ai.shyly.assistant.ui.orb.MascotMood
import ai.shyly.assistant.ui.orb.MascotOrb
import kotlin.math.cos
import kotlin.math.sin

/**
 * Command-Hub screens (SHYLY AI 2.0.0). Pure UI: every value arrives via
 * parameters and every action leaves via a callback lambda — the parent
 * wires real executors (flashlight, media keys, intents). Null values render
 * an explicit "Unavailable" state; nothing here invents device data.
 */

// ---------------------------------------------------------------------------
// Shared pieces
// ---------------------------------------------------------------------------

/** Fluid staggered entrance: spring rise + fade, delayed by [index]. */
@Composable
private fun Staggered(index: Int, reducedMotion: Boolean, content: @Composable () -> Unit) {
    val progress = remember { Animatable(if (reducedMotion) 1f else 0f) }
    LaunchedEffect(reducedMotion) {
        if (reducedMotion) {
            progress.snapTo(1f)
        } else if (progress.value < 1f) {
            kotlinx.coroutines.delay(index * 70L)
            progress.animateTo(1f, spring(dampingRatio = 0.78f, stiffness = 260f))
        }
    }
    Box(
        Modifier.graphicsLayer {
            alpha = progress.value.coerceIn(0f, 1f)
            translationY = (1f - progress.value) * 42f
            val s = 0.97f + 0.03f * progress.value
            scaleX = s
            scaleY = s
        },
    ) { content() }
}

@Composable
private fun ScreenColumn(
    modifier: Modifier,
    content: @Composable ColumnScopeX.() -> Unit,
) {
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) { ColumnScopeX(this).content() }
}

/** Tiny wrapper so screens can call [Staggered] rows in order. */
private class ColumnScopeX(val column: androidx.compose.foundation.layout.ColumnScope)

@Composable
private fun MascotHeader(
    mood: MascotMood,
    title: String,
    subtitle: String,
    reducedMotion: Boolean,
    mascotSize: Dp = 168.dp,
) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        MascotOrb(mood = mood, modifier = Modifier.size(mascotSize), reducedMotion = reducedMotion)
        Text(
            title,
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(4.dp))
        Text(
            subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun GradientButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val haptics = LocalHapticFeedback.current
    val gradient = Brush.horizontalGradient(
        listOf(Color(0xFF35C8FF), Color(0xFF8B5CFF), Color(0xFFFF7AC6)),
    )
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(if (enabled) gradient else Brush.horizontalGradient(listOf(Color.Gray, Color.Gray)))
            .clickable(enabled = enabled, role = Role.Button) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(horizontal = 22.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            color = Color.White,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun GlassActionRow(
    glyph: HubGlyph,
    title: String,
    subtitle: String,
    onClick: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
) {
    val haptics = LocalHapticFeedback.current
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) {
                    Modifier.clickable(role = Role.Button) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onClick()
                    }
                } else {
                    Modifier
                },
            )
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        listOf(colors.tertiary.copy(alpha = 0.28f), colors.secondary.copy(alpha = 0.28f)),
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) { HubGlyphIcon(glyph, size = 21.dp, color = colors.onSurface) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        if (trailing != null) trailing()
    }
}

@Composable
private fun Pill(
    text: String,
    selected: Boolean = false,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(999.dp)
    Box(
        modifier
            .clip(shape)
            .background(
                if (selected) {
                    Brush.horizontalGradient(listOf(Color(0xFF35C8FF), Color(0xFF8B5CFF)))
                } else {
                    Brush.horizontalGradient(
                        listOf(colors.surfaceVariant.copy(alpha = 0.55f), colors.surfaceVariant.copy(alpha = 0.55f)),
                    )
                },
            )
            .border(1.dp, colors.outlineVariant.copy(alpha = 0.7f), shape)
            .clickable(enabled = enabled, role = Role.Button) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .heightIn(min = 44.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) Color.White else colors.onSurface,
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.semantics { heading() },
    )
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    val haptics = LocalHapticFeedback.current
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onCheckedChange(it)
            },
        )
    }
}

@Composable
private fun StatRow(label: String, percent: Int?) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text(
                if (percent != null) "${percent.coerceIn(0, 100)}%" else "Unavailable",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(6.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(7.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(colors.surfaceVariant.copy(alpha = 0.6f)),
        ) {
            if (percent != null) {
                Box(
                    Modifier
                        .fillMaxWidth(percent.coerceIn(0, 100) / 100f)
                        .height(7.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(
                            Brush.horizontalGradient(
                                listOf(Color(0xFF35E0FF), Color(0xFF8B5CFF), Color(0xFFFF7AC6)),
                            ),
                        ),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Welcome
// ---------------------------------------------------------------------------

@Composable
fun WelcomeScreen(
    onStart: () -> Unit,
    modifier: Modifier = Modifier,
    reducedMotion: Boolean = false,
) {
    ScreenColumn(modifier) {
        Staggered(0, reducedMotion) {
            MascotHeader(
                mood = MascotMood.HAPPY,
                title = "Shyly AI",
                subtitle = "Your cute, brilliant assistant — voice-first, in English, Hindi, Nepali and Bhojpuri.",
                reducedMotion = reducedMotion,
                mascotSize = 236.dp,
            )
        }
        Staggered(1, reducedMotion) {
            GlassPanel(Modifier.fillMaxWidth(), contentPadding = PaddingValues(18.dp)) {
                GlassActionRow(HubGlyph.MIC, "Talk naturally", "Tap the mascot or the mic and just ask.")
                GlassActionRow(HubGlyph.GRID, "Control your phone", "Flashlight, volume, panels and more — by voice.")
                GlassActionRow(HubGlyph.MUSIC, "Music & video", "Play songs, search YouTube, cast to your TV.")
                GlassActionRow(HubGlyph.SHIELD, "Safe by design", "Calls and messages ask you first. Always.")
            }
        }
        Staggered(2, reducedMotion) {
            GradientButton("✦  Start Talking with Shyly", onClick = onStart)
        }
        Staggered(3, reducedMotion) {
            Text(
                "Hello! I'm Shyly. How can I make your day easier?",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Device controller
// ---------------------------------------------------------------------------

/**
 * @param flashlightOn null = torch state unavailable (toggle disabled).
 * @param onPanel panel key: "wifi", "bluetooth", "airplane", "dnd",
 *   "brightness" or "sound".
 * @param volumePercent null = unavailable. [onVolume] receives 0..100.
 * @param batteryPercent / [storageUsedPercent] / [ramUsedPercent] null =
 *   unavailable; never estimated here.
 */
@Composable
fun DeviceControllerScreen(
    flashlightOn: Boolean?,
    onFlashlight: (Boolean) -> Unit,
    onPanel: (String) -> Unit,
    volumePercent: Int?,
    onVolume: (Int) -> Unit,
    batteryPercent: Int?,
    storageUsedPercent: Int?,
    ramUsedPercent: Int?,
    modifier: Modifier = Modifier,
    reducedMotion: Boolean = false,
) {
    var volume by remember(volumePercent) { mutableStateOf((volumePercent ?: 0).toFloat()) }
    ScreenColumn(modifier) {
        Staggered(0, reducedMotion) {
            MascotHeader(
                MascotMood.CONTROLLER, "Device Controller",
                "Optimizing your phone, one tap at a time.", reducedMotion,
            )
        }
        Staggered(1, reducedMotion) {
            GlassPanel(Modifier.fillMaxWidth(), contentPadding = PaddingValues(18.dp)) {
                SectionLabel("QUICK CONTROLS")
                Spacer(Modifier.height(8.dp))
                GlassActionRow(
                    HubGlyph.BOLT, "Flashlight",
                    when (flashlightOn) {
                        true -> "On"
                        false -> "Off"
                        null -> "Unavailable on this device"
                    },
                    trailing = {
                        Switch(
                            checked = flashlightOn == true,
                            enabled = flashlightOn != null,
                            onCheckedChange = onFlashlight,
                        )
                    },
                )
                if (volumePercent != null) {
                    GlassActionRow(HubGlyph.SPEAKER, "Volume", "${volume.toInt()}%")
                    Slider(
                        value = volume,
                        onValueChange = { volume = it },
                        onValueChangeFinished = { onVolume(volume.toInt()) },
                        valueRange = 0f..100f,
                        modifier = Modifier.semantics { contentDescription = "Volume" },
                    )
                } else {
                    GlassActionRow(HubGlyph.SPEAKER, "Volume", "Unavailable")
                }
            }
        }
        Staggered(2, reducedMotion) {
            GlassPanel(Modifier.fillMaxWidth(), contentPadding = PaddingValues(18.dp)) {
                SectionLabel("SYSTEM PANELS")
                Spacer(Modifier.height(12.dp))
                val panels = listOf(
                    "wifi" to "Wi-Fi", "bluetooth" to "Bluetooth",
                    "airplane" to "Airplane", "dnd" to "Do Not Disturb",
                    "brightness" to "Brightness", "sound" to "Sound",
                )
                panels.chunked(3).forEach { row ->
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        row.forEach { (key, label) ->
                            Pill(label, modifier = Modifier.weight(1f)) { onPanel(key) }
                        }
                    }
                }
                Text(
                    "Panels open your phone's own settings — Shyly never changes them silently.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Staggered(3, reducedMotion) {
            GlassPanel(Modifier.fillMaxWidth(), contentPadding = PaddingValues(18.dp)) {
                SectionLabel("DEVICE")
                Spacer(Modifier.height(8.dp))
                StatRow("Battery", batteryPercent)
                StatRow("Storage used", storageUsedPercent)
                StatRow("RAM used", ramUsedPercent)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Music
// ---------------------------------------------------------------------------

/**
 * @param onMediaKey "previous", "play_pause", "next", "shuffle" or "repeat".
 * @param onOpenApp app label chosen by the user, e.g. "Spotify".
 * @param onSleepTimer minutes (15, 30 or 60).
 * @param nowPlayingTitle null = no playback info available (shown honestly).
 */
@Composable
fun MusicScreen(
    onMediaKey: (String) -> Unit,
    onOpenApp: (String) -> Unit,
    onSleepTimer: (Int) -> Unit,
    nowPlayingTitle: String? = null,
    nowPlayingArtist: String? = null,
    isPlaying: Boolean? = null,
    modifier: Modifier = Modifier,
    reducedMotion: Boolean = false,
) {
    ScreenColumn(modifier) {
        Staggered(0, reducedMotion) {
            MascotHeader(
                MascotMood.MUSIC, "Music",
                "Play something happy & relaxing.", reducedMotion,
            )
        }
        Staggered(1, reducedMotion) {
            GlassPanel(Modifier.fillMaxWidth(), contentPadding = PaddingValues(18.dp)) {
                if (nowPlayingTitle != null) {
                    Text(nowPlayingTitle, style = MaterialTheme.typography.titleMedium)
                    if (!nowPlayingArtist.isNullOrBlank()) {
                        Text(
                            nowPlayingArtist,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        when (isPlaying) {
                            true -> "Now playing"
                            false -> "Paused"
                            null -> "Playback state unavailable"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text("Nothing playing", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "No playback info available. Open a music app or ask Shyly to play a song.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(16.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TransportButton(HubGlyph.PREV, "Previous track") { onMediaKey("previous") }
                    TransportButton(
                        if (isPlaying == true) HubGlyph.PAUSE else HubGlyph.PLAY,
                        if (isPlaying == true) "Pause" else "Play",
                        big = true,
                    ) { onMediaKey("play_pause") }
                    TransportButton(HubGlyph.NEXT, "Next track") { onMediaKey("next") }
                }
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Pill("Shuffle") { onMediaKey("shuffle") }
                    Pill("Repeat") { onMediaKey("repeat") }
                }
            }
        }
        Staggered(2, reducedMotion) {
            GlassPanel(Modifier.fillMaxWidth(), contentPadding = PaddingValues(18.dp)) {
                SectionLabel("OPEN MUSIC APP")
                Spacer(Modifier.height(12.dp))
                listOf("Spotify", "YouTube Music", "Apple Music").chunked(2).forEach { row ->
                    Row(
                        Modifier.padding(bottom = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        row.forEach { app -> Pill(app) { onOpenApp(app) } }
                    }
                }
            }
        }
        Staggered(3, reducedMotion) {
            GlassPanel(Modifier.fillMaxWidth(), contentPadding = PaddingValues(18.dp)) {
                GlassActionRow(HubGlyph.MOON, "Sleep timer", "Stop the music after…")
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf(15, 30, 60).forEach { minutes ->
                        Pill("$minutes min") { onSleepTimer(minutes) }
                    }
                }
            }
        }
    }
}

@Composable
private fun TransportButton(
    glyph: HubGlyph,
    label: String,
    big: Boolean = false,
    onClick: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier
            .size(if (big) 72.dp else 54.dp)
            .clip(CircleShape)
            .background(
                if (big) {
                    Brush.linearGradient(listOf(Color(0xFF35C8FF), Color(0xFF8B5CFF), Color(0xFFFF7AC6)))
                } else {
                    Brush.linearGradient(
                        listOf(colors.surfaceVariant.copy(alpha = 0.6f), colors.surfaceVariant.copy(alpha = 0.6f)),
                    )
                },
            )
            .clickable(role = Role.Button) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        HubGlyphIcon(glyph, size = if (big) 30.dp else 24.dp, color = if (big) Color.White else colors.onSurface)
    }
}

// ---------------------------------------------------------------------------
// Media / YouTube
// ---------------------------------------------------------------------------

@Composable
fun MediaScreen(
    onYouTubeSearch: (String) -> Unit,
    onCast: () -> Unit,
    modifier: Modifier = Modifier,
    reducedMotion: Boolean = false,
) {
    var query by remember { mutableStateOf("") }
    ScreenColumn(modifier) {
        Staggered(0, reducedMotion) {
            MascotHeader(
                MascotMood.VIDEO, "Media",
                "Open YouTube and search — hands free.", reducedMotion,
            )
        }
        Staggered(1, reducedMotion) {
            GlassPanel(Modifier.fillMaxWidth(), contentPadding = PaddingValues(18.dp)) {
                SectionLabel("YOUTUBE SEARCH")
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Search YouTube") },
                    placeholder = { Text("e.g. tech reviews") },
                )
                Spacer(Modifier.height(12.dp))
                GradientButton(
                    "Search on YouTube",
                    onClick = { onYouTubeSearch(query.trim()) },
                    enabled = query.isNotBlank(),
                )
                Spacer(Modifier.height(14.dp))
                listOf("Trending videos", "Tech reviews", "Lo-fi beats").chunked(2).forEach { row ->
                    Row(
                        Modifier.padding(bottom = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        row.forEach { chip -> Pill(chip) { onYouTubeSearch(chip) } }
                    }
                }
            }
        }
        Staggered(2, reducedMotion) {
            GlassPanel(Modifier.fillMaxWidth(), contentPadding = PaddingValues(18.dp)) {
                GlassActionRow(
                    HubGlyph.CAST, "Cast to Smart TV",
                    "Opens your phone's cast picker.",
                    onClick = onCast,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Security
// ---------------------------------------------------------------------------

/**
 * @param lockStatus real status text from the parent (blank = unavailable).
 * @param accessibilityEnabled null = unknown / not checked yet.
 */
@Composable
fun SecurityScreen(
    lockStatus: String,
    onOpenSecuritySettings: () -> Unit,
    accessibilityEnabled: Boolean?,
    onOpenAccessibility: () -> Unit,
    modifier: Modifier = Modifier,
    reducedMotion: Boolean = false,
) {
    ScreenColumn(modifier) {
        Staggered(0, reducedMotion) {
            MascotHeader(
                MascotMood.SECURITY, "Security & Access",
                "Your phone, guarded gently.", reducedMotion,
            )
        }
        Staggered(1, reducedMotion) {
            GlassPanel(Modifier.fillMaxWidth(), contentPadding = PaddingValues(18.dp)) {
                GlassActionRow(
                    HubGlyph.LOCK, "Screen lock",
                    lockStatus.ifBlank { "Lock status unavailable" },
                )
                Spacer(Modifier.height(10.dp))
                GradientButton("Open security settings", onClick = onOpenSecuritySettings)
            }
        }
        Staggered(2, reducedMotion) {
            GlassPanel(Modifier.fillMaxWidth(), contentPadding = PaddingValues(18.dp)) {
                GlassActionRow(
                    HubGlyph.ACCESSIBILITY, "Accessibility service",
                    when (accessibilityEnabled) {
                        true -> "Enabled — Shyly can help across apps"
                        false -> "Not enabled"
                        null -> "Status unavailable"
                    },
                )
                Spacer(Modifier.height(10.dp))
                GradientButton("Open accessibility settings", onClick = onOpenAccessibility)
                Spacer(Modifier.height(10.dp))
                Text(
                    "Shyly only uses accessibility with your permission, and always asks before calls or messages.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Command Hub settings
// ---------------------------------------------------------------------------

/**
 * @param gatewayStatus real gateway health text (blank = unavailable).
 * @param liveApiKey current key value held by the parent in secure storage;
 *   rendered masked only. [onLiveApiKeyChange] receives edits to persist
 *   securely — never log or store it in plain preferences.
 */
@Composable
fun CommandHubSettingsScreen(
    prefs: AssistantPrefs,
    onGlassBlurChange: (Float) -> Unit,
    onGlassTintChange: (Float) -> Unit,
    onLanguageModeChange: (LanguageMode) -> Unit,
    onConfirmCallsChange: (Boolean) -> Unit,
    onConfirmMessagesChange: (Boolean) -> Unit,
    onDynamicColorChange: (Boolean) -> Unit,
    onAmoledChange: (Boolean) -> Unit,
    onOpenDefaultAssistantSettings: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onAgentHandsChange: (Boolean) -> Unit = {},
    gatewayStatus: String,
    liveEnabled: Boolean,
    onLiveEnabledChange: (Boolean) -> Unit,
    liveApiKey: String,
    onLiveApiKeyChange: (String) -> Unit,
    agentBrainUseOpenRouter: Boolean = false,
    onAgentBrainUseOpenRouterChange: (Boolean) -> Unit = {},
    agentBrainUrl: String = "",
    onAgentBrainUrlChange: (String) -> Unit = {},
    agentBrainModel: String = "",
    onAgentBrainModelChange: (String) -> Unit = {},
    agentBrainKey: String = "",
    onAgentBrainKeyChange: (String) -> Unit = {},
    modifier: Modifier = Modifier,
    reducedMotion: Boolean = false,
) {
    ScreenColumn(modifier) {
        Staggered(0, reducedMotion) {
            MascotHeader(
                MascotMood.SLEEPY, "Command Hub Settings",
                "Always ready to assist — tuned your way.", reducedMotion,
            )
        }
        Staggered(1, reducedMotion) {
            GlassPanel(Modifier.fillMaxWidth(), contentPadding = PaddingValues(18.dp)) {
                SectionLabel("LIQUID GLASS")
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth()) {
                    Text("Glass blur", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    Text("${prefs.glassBlur.toInt()} dp", style = MaterialTheme.typography.bodySmall)
                }
                Slider(
                    value = prefs.glassBlur,
                    onValueChange = onGlassBlurChange,
                    valueRange = 0f..AssistantPrefs.MAX_GLASS_BLUR,
                    modifier = Modifier.semantics { contentDescription = "Glass blur" },
                )
                Row(Modifier.fillMaxWidth()) {
                    Text("Glass tint", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    Text("${(prefs.glassTint * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                }
                Slider(
                    value = prefs.glassTint,
                    onValueChange = onGlassTintChange,
                    valueRange = 0f..1f,
                    modifier = Modifier.semantics { contentDescription = "Glass tint" },
                )
                Text(
                    "Cyan → violet tint. Real blur needs Android 12+; older phones use translucent glass.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Staggered(2, reducedMotion) {
            GlassPanel(Modifier.fillMaxWidth(), contentPadding = PaddingValues(18.dp)) {
                SectionLabel("LANGUAGE")
                Spacer(Modifier.height(12.dp))
                LanguageMode.entries.chunked(3).forEach { row ->
                    Row(
                        Modifier.padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        row.forEach { mode ->
                            Pill(mode.title, selected = mode == prefs.languageMode) {
                                onLanguageModeChange(mode)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Auto follows the language you speak or type.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Staggered(3, reducedMotion) {
            GlassPanel(Modifier.fillMaxWidth(), contentPadding = PaddingValues(18.dp)) {
                SectionLabel("CONFIRMATIONS")
                Spacer(Modifier.height(6.dp))
                ToggleRow(
                    "Confirm before calls", "Shyly asks before dialing anyone.",
                    prefs.confirmCalls, onConfirmCallsChange,
                )
                ToggleRow(
                    "Confirm before messages", "Shyly asks before sending a message.",
                    prefs.confirmMessages, onConfirmMessagesChange,
                )
            }
        }
        Staggered(4, reducedMotion) {
            GlassPanel(Modifier.fillMaxWidth(), contentPadding = PaddingValues(18.dp)) {
                SectionLabel("APPEARANCE")
                Spacer(Modifier.height(6.dp))
                ToggleRow(
                    "Dynamic color", "Match your wallpaper colours.",
                    prefs.dynamicColor, onDynamicColorChange,
                )
                ToggleRow(
                    "AMOLED black", "True-black background for OLED screens.",
                    prefs.amoled, onAmoledChange,
                )
            }
        }
        Staggered(45, reducedMotion) {
            GlassPanel(Modifier.fillMaxWidth(), contentPadding = PaddingValues(18.dp)) {
                SectionLabel("AGENT HANDS")
                Spacer(Modifier.height(6.dp))
                ToggleRow(
                    "Agent Hands 5.1", "Vision + OCR eyes, tap, type and scroll for you. Say \"agent open YouTube and search lofi\" for the 20-step agent loop. Banking, payment and password screens stay blocked.",
                    prefs.agentHandsEnabled, onAgentHandsChange,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Then tap Accessibility settings below, open Installed apps, choose SHYLY AI and turn it on. A Stop pill shows while Shyly acts. Calls and messages always ask first. On-device brains: OCR, vision, language, smart replies, translate. Wake word is not faked: set Shyly as default assistant and use the assistant gesture.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Staggered(46, reducedMotion) {
            GlassPanel(Modifier.fillMaxWidth(), contentPadding = PaddingValues(18.dp)) {
                SectionLabel("AGENT BRAIN (OPTIONAL)")
                Spacer(Modifier.height(6.dp))
                ToggleRow(
                    "Use my OpenRouter brain",
                    "Off = Shyly Gemini gateway (no key needed). On = your OpenRouter key and model drive the agent loop.",
                    agentBrainUseOpenRouter, onAgentBrainUseOpenRouterChange,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = agentBrainUrl,
                    onValueChange = onAgentBrainUrlChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    enabled = agentBrainUseOpenRouter,
                    label = { Text("API URL") },
                    placeholder = { Text("https://openrouter.ai/api/v1/chat/completions") },
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = agentBrainModel,
                    onValueChange = onAgentBrainModelChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    enabled = agentBrainUseOpenRouter,
                    label = { Text("Model") },
                    placeholder = { Text("Model name from OpenRouter") },
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = agentBrainKey,
                    onValueChange = onAgentBrainKeyChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    enabled = agentBrainUseOpenRouter,
                    label = { Text("API key") },
                    placeholder = { Text("Paste your key") },
                    visualTransformation = PasswordVisualTransformation(),
                    supportingText = {
                        Text("Masked. Stored encrypted on this phone, never shown or shared.")
                    },
                )
            }
        }
        Staggered(5, reducedMotion) {
            GlassPanel(Modifier.fillMaxWidth(), contentPadding = PaddingValues(18.dp)) {
                SectionLabel("ASSISTANT")
                Spacer(Modifier.height(10.dp))
                GradientButton("Set as default assistant", onClick = onOpenDefaultAssistantSettings)
                Spacer(Modifier.height(10.dp))
                GradientButton("Accessibility settings", onClick = onOpenAccessibilitySettings)
                Spacer(Modifier.height(12.dp))
                GlassActionRow(
                    HubGlyph.SHIELD, "Gateway",
                    gatewayStatus.ifBlank { "Gateway status unavailable" },
                )
            }
        }
        Staggered(6, reducedMotion) {
            GlassPanel(Modifier.fillMaxWidth(), contentPadding = PaddingValues(18.dp)) {
                SectionLabel("LIVE VOICE (OPTIONAL)")
                Spacer(Modifier.height(6.dp))
                ToggleRow(
                    "Live voice mode", "Realtime conversation. Off by default.",
                    liveEnabled, onLiveEnabledChange,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = liveApiKey,
                    onValueChange = onLiveApiKeyChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    enabled = liveEnabled,
                    label = { Text("Live API key") },
                    placeholder = { Text("Paste your key") },
                    visualTransformation = PasswordVisualTransformation(),
                    supportingText = {
                        Text("Masked. Stored securely by the app, never shown or shared.")
                    },
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Hand-drawn glyphs (no icon-font dependency, matching ui/assistant/Icons.kt)
// ---------------------------------------------------------------------------

internal enum class HubGlyph {
    MIC, GRID, MUSIC, SHIELD, BOLT, SPEAKER, MOON, CAST, LOCK,
    ACCESSIBILITY, PLAY, PAUSE, PREV, NEXT, SEARCH, HOME, VIDEO, GEAR,
}

@Composable
internal fun HubGlyphIcon(
    glyph: HubGlyph,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    color: Color = MaterialTheme.colorScheme.onSurface,
) {
    Canvas(modifier.size(size).clearAndSetSemantics {}) {
        val s = this.size.minDimension / 24f
        fun p(x: Float, y: Float) = Offset(x * s, y * s)
        val stroke = Stroke(width = 1.8f * s, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(color, p(x1, y1), p(x2, y2), strokeWidth = 1.8f * s, cap = StrokeCap.Round)
        fun path(fill: Boolean = false, block: Path.() -> Unit) =
            drawPath(Path().apply(block), color, style = if (fill) androidx.compose.ui.graphics.drawscope.Fill else stroke)

        when (glyph) {
            HubGlyph.MIC -> {
                drawRoundRect(color, p(9f, 3f), Size(6f * s, 11f * s), CornerRadius(3f * s), style = stroke)
                path { moveTo(5.5f * s, 11f * s); cubicTo(5.5f * s, 19.5f * s, 18.5f * s, 19.5f * s, 18.5f * s, 11f * s) }
                line(12f, 18.5f, 12f, 21.5f); line(8.5f, 21.5f, 15.5f, 21.5f)
            }
            HubGlyph.GRID -> {
                listOf(4f to 4f, 14f to 4f, 4f to 14f, 14f to 14f).forEach { (x, y) ->
                    drawRoundRect(color, p(x, y), Size(6f * s, 6f * s), CornerRadius(2f * s), style = stroke)
                }
            }
            HubGlyph.MUSIC -> {
                path { moveTo(9f * s, 18f * s); lineTo(9f * s, 5f * s); lineTo(19f * s, 3.5f * s); lineTo(19f * s, 16f * s) }
                drawCircle(color, 3f * s, p(6.5f, 18f), style = stroke)
                drawCircle(color, 3f * s, p(16.5f, 16f), style = stroke)
                line(9f, 8.5f, 19f, 7f)
            }
            HubGlyph.SHIELD -> {
                path {
                    moveTo(12f * s, 3f * s); lineTo(19f * s, 5.5f * s); lineTo(19f * s, 11f * s)
                    cubicTo(19f * s, 16.5f * s, 15.5f * s, 19.5f * s, 12f * s, 21f * s)
                    cubicTo(8.5f * s, 19.5f * s, 5f * s, 16.5f * s, 5f * s, 11f * s)
                    lineTo(5f * s, 5.5f * s); close()
                }
                path { moveTo(9f * s, 11.5f * s); lineTo(11.2f * s, 13.7f * s); lineTo(15.2f * s, 9.3f * s) }
            }
            HubGlyph.BOLT -> path(fill = true) {
                moveTo(13f * s, 2.5f * s); lineTo(5f * s, 13.5f * s); lineTo(10.5f * s, 13.5f * s)
                lineTo(9.5f * s, 21.5f * s); lineTo(19f * s, 10f * s); lineTo(13.2f * s, 10f * s); close()
            }
            HubGlyph.SPEAKER -> {
                path {
                    moveTo(4f * s, 10f * s); lineTo(8f * s, 10f * s); lineTo(13f * s, 5.5f * s)
                    lineTo(13f * s, 18.5f * s); lineTo(8f * s, 14f * s); lineTo(4f * s, 14f * s); close()
                }
                path { moveTo(16f * s, 9.5f * s); quadraticBezierTo(18.5f * s, 12f * s, 16f * s, 14.5f * s) }
                path { moveTo(18.5f * s, 7f * s); quadraticBezierTo(22f * s, 12f * s, 18.5f * s, 17f * s) }
            }
            HubGlyph.MOON -> path {
                moveTo(20f * s, 15.5f * s)
                cubicTo(16f * s, 19f * s, 9f * s, 19.5f * s, 6f * s, 15f * s)
                cubicTo(3.5f * s, 11f * s, 5f * s, 5.5f * s, 9.5f * s, 3.5f * s)
                cubicTo(8f * s, 8f * s, 10f * s, 12f * s, 14f * s, 14f * s)
                cubicTo(16f * s, 15f * s, 18.5f * s, 15.5f * s, 20f * s, 15.5f * s); close()
            }
            HubGlyph.CAST -> {
                drawRoundRect(color, p(3f, 5f), Size(18f * s, 13f * s), CornerRadius(2.5f * s), style = stroke)
                path { moveTo(6.5f * s, 15f * s); quadraticBezierTo(6.5f * s, 11.5f * s, 10f * s, 11.5f * s) }
                path { moveTo(6.5f * s, 18f * s); quadraticBezierTo(6.5f * s, 9f * s, 15.5f * s, 9f * s) }
                drawCircle(color, 1.2f * s, p(6.5f, 15.8f))
            }
            HubGlyph.LOCK -> {
                drawRoundRect(color, p(5.5f, 10.5f), Size(13f * s, 9.5f * s), CornerRadius(2.5f * s), style = stroke)
                path { moveTo(8.5f * s, 10.5f * s); lineTo(8.5f * s, 7.5f * s); cubicTo(8.5f * s, 4f * s, 15.5f * s, 4f * s, 15.5f * s, 7.5f * s); lineTo(15.5f * s, 10.5f * s) }
                drawCircle(color, 1.6f * s, p(12f, 15.2f))
            }
            HubGlyph.ACCESSIBILITY -> {
                drawCircle(color, 2f * s, p(12f, 4.5f), style = stroke)
                line(5f, 9f, 19f, 9f); line(12f, 9f, 12f, 14.5f)
                line(12f, 14.5f, 9f, 20.5f); line(12f, 14.5f, 15f, 20.5f)
            }
            HubGlyph.PLAY -> path(fill = true) {
                moveTo(8f * s, 5.5f * s); lineTo(18.5f * s, 12f * s); lineTo(8f * s, 18.5f * s); close()
            }
            HubGlyph.PAUSE -> { line(9f, 5.5f, 9f, 18.5f); line(15f, 5.5f, 15f, 18.5f) }
            HubGlyph.PREV -> {
                path(fill = true) { moveTo(17f * s, 6f * s); lineTo(9f * s, 12f * s); lineTo(17f * s, 18f * s); close() }
                line(6.5f, 6f, 6.5f, 18f)
            }
            HubGlyph.NEXT -> {
                path(fill = true) { moveTo(7f * s, 6f * s); lineTo(15f * s, 12f * s); lineTo(7f * s, 18f * s); close() }
                line(17.5f, 6f, 17.5f, 18f)
            }
            HubGlyph.SEARCH -> {
                drawCircle(color, 6.5f * s, p(11f, 11f), style = stroke)
                line(16f, 16f, 20.5f, 20.5f)
            }
            HubGlyph.HOME -> {
                path {
                    moveTo(4.5f * s, 11f * s); lineTo(12f * s, 4f * s); lineTo(19.5f * s, 11f * s)
                    lineTo(18f * s, 11f * s); lineTo(18f * s, 20f * s); lineTo(6f * s, 20f * s)
                    lineTo(6f * s, 11f * s); close()
                }
                drawCircle(color, 1.8f * s, p(12f, 15f))
            }
            HubGlyph.VIDEO -> {
                drawRoundRect(color, p(3.5f, 6f), Size(17f * s, 12f * s), CornerRadius(3f * s), style = stroke)
                path(fill = true) { moveTo(10.5f * s, 9.5f * s); lineTo(15.5f * s, 12f * s); lineTo(10.5f * s, 14.5f * s); close() }
            }
            HubGlyph.GEAR -> {
                drawCircle(color, 3.4f * s, p(12f, 12f), style = stroke)
                for (i in 0 until 8) {
                    val a = i * Math.PI / 4.0
                    line(
                        12f + (6.4f * cos(a)).toFloat(), 12f + (6.4f * sin(a)).toFloat(),
                        12f + (9.2f * cos(a)).toFloat(), 12f + (9.2f * sin(a)).toFloat(),
                    )
                }
            }
        }
    }
}
