package ai.shyly.assistant.ui.assistant

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.shyly.assistant.ui.orb.MascotMood
import ai.shyly.assistant.ui.orb.MascotOrb
import ai.shyly.assistant.ui.screens.HubGlyph
import ai.shyly.assistant.ui.screens.HubGlyphIcon
import ai.shyly.assistant.ui.theme.LocalShylyGlass

/** Command-Hub destinations, in bottom-nav order. */
enum class HubTab(val label: String) {
    HOME("Home"),
    CONTROLS("Controls"),
    MUSIC("Music"),
    MEDIA("Media"),
    SECURITY("Security"),
    SETTINGS("Settings"),
}

/**
 * Bottom-nav shell for the Command Hub. [homeContent] is the existing
 * assistant screen; the other slots take the matching HubScreens composable
 * (DeviceControllerScreen, MusicScreen, MediaScreen, SecurityScreen,
 * CommandHubSettingsScreen) wired by the parent. A compact [MascotOrb]
 * header (mood + status) sits above every non-Home tab — Home already has
 * its own orb, so it is never doubled.
 *
 * Selection is uncontrolled by default; pass [selectedTab] +
 * [onTabSelected] to control it (e.g. voice command "open music").
 */
@Composable
fun HomeHub(
    mood: MascotMood,
    modifier: Modifier = Modifier,
    audioLevel: Float = 0f,
    reducedMotion: Boolean = false,
    statusText: String = "",
    selectedTab: HubTab? = null,
    onTabSelected: ((HubTab) -> Unit)? = null,
    homeContent: @Composable () -> Unit,
    controlsContent: @Composable () -> Unit = {},
    musicContent: @Composable () -> Unit = {},
    mediaContent: @Composable () -> Unit = {},
    securityContent: @Composable () -> Unit = {},
    settingsContent: @Composable () -> Unit = {},
) {
    var internalTab by rememberSaveable { mutableStateOf(HubTab.HOME) }
    val tab = selectedTab ?: internalTab
    fun select(next: HubTab) {
        if (selectedTab == null) internalTab = next
        onTabSelected?.invoke(next)
    }

    Column(modifier.fillMaxSize().safeDrawingPadding()) {
        if (tab != HubTab.HOME) {
            HubHeader(mood = mood, audioLevel = audioLevel, reducedMotion = reducedMotion, statusText = statusText)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            AnimatedContent(
                targetState = tab,
                transitionSpec = {
                    if (reducedMotion) {
                        fadeIn(tween(1)) togetherWith fadeOut(tween(1))
                    } else {
                        val direction = if (targetState.ordinal >= initialState.ordinal) 1 else -1
                        (fadeIn(tween(220)) + slideInHorizontally(spring(stiffness = 320f)) { it / 6 * direction })
                            .togetherWith(
                                fadeOut(tween(160)) +
                                    slideOutHorizontally(spring(stiffness = 320f)) { -it / 6 * direction },
                            )
                    }
                },
                label = "hub tab",
            ) { current ->
                when (current) {
                    HubTab.HOME -> homeContent()
                    HubTab.CONTROLS -> controlsContent()
                    HubTab.MUSIC -> musicContent()
                    HubTab.MEDIA -> mediaContent()
                    HubTab.SECURITY -> securityContent()
                    HubTab.SETTINGS -> settingsContent()
                }
            }
        }
        HubBottomNav(selected = tab, reducedMotion = reducedMotion, onSelect = ::select)
    }
}

@Composable
private fun HubHeader(
    mood: MascotMood,
    audioLevel: Float,
    reducedMotion: Boolean,
    statusText: String,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MascotOrb(
            mood = mood,
            modifier = Modifier.size(64.dp),
            audioLevel = audioLevel,
            reducedMotion = reducedMotion,
        )
        Spacer(Modifier.width(10.dp))
        Column {
            Text("Shyly AI", style = MaterialTheme.typography.titleMedium)
            Text(
                statusText.ifBlank { moodStatusText(mood) },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun moodStatusText(mood: MascotMood): String = when (mood) {
    MascotMood.IDLE -> "Ready when you are"
    MascotMood.LISTENING -> "Listening…"
    MascotMood.THINKING -> "Thinking…"
    MascotMood.SPEAKING -> "Speaking"
    MascotMood.HAPPY -> "Happy to help"
    MascotMood.MUSIC -> "Music mode"
    MascotMood.VIDEO -> "Media mode"
    MascotMood.CONTROLLER -> "Device controller"
    MascotMood.SECURITY -> "Guarding your phone"
    MascotMood.SLEEPY -> "Always ready to assist"
    MascotMood.ERROR -> "Something interrupted that"
    MascotMood.CONFUSED -> "Let me make sure I understood"
}

@Composable
private fun HubBottomNav(
    selected: HubTab,
    reducedMotion: Boolean,
    onSelect: (HubTab) -> Unit,
) {
    val glass = LocalShylyGlass.current
    val colors = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val shape = RoundedCornerShape(28.dp)
    val tabs = HubTab.entries
    val glyphs = listOf(
        HubGlyph.HOME, HubGlyph.GRID, HubGlyph.MUSIC,
        HubGlyph.VIDEO, HubGlyph.SHIELD, HubGlyph.GEAR,
    )

    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(glass.fillTop, glass.fillBottom)), shape)
            .border(
                1.dp,
                Brush.linearGradient(listOf(glass.edgeCyan, glass.edgeNeutral, glass.edgeViolet)),
                shape,
            )
            .padding(vertical = 8.dp),
    ) {
        val slotWidth = maxWidth / tabs.size
        // Animated gradient indicator sliding under the selected tab.
        val indicatorOffset by animateDpAsState(
            targetValue = slotWidth * selected.ordinal,
            animationSpec = if (reducedMotion) tween(1) else spring(dampingRatio = 0.8f, stiffness = 380f),
            label = "hub nav indicator",
        )
        Box(
            Modifier
                .offset(x = indicatorOffset + 6.dp)
                .width(slotWidth - 12.dp)
                .height(52.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            Color(0xFF35C8FF).copy(alpha = 0.30f),
                            Color(0xFF8B5CFF).copy(alpha = 0.30f),
                            Color(0xFFFF7AC6).copy(alpha = 0.30f),
                        ),
                    ),
                ),
        )
        Row(Modifier.fillMaxWidth()) {
            tabs.forEachIndexed { index, tab ->
                val isSelected = tab == selected
                Column(
                    Modifier
                        .width(slotWidth)
                        .height(52.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .clickable(role = Role.Tab) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelect(tab)
                        }
                        .semantics {
                            contentDescription = tab.label
                            this.selected = isSelected
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(Modifier.height(5.dp))
                    HubGlyphIcon(
                        glyphs[index],
                        size = 23.dp,
                        color = if (isSelected) colors.onSurface else colors.onSurfaceVariant,
                    )
                    Text(
                        tab.label,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = if (isSelected) colors.onSurface else colors.onSurfaceVariant,
                        maxLines = 1,
                    )
                    if (isSelected) {
                        Spacer(Modifier.height(2.dp))
                        Box(
                            Modifier
                                .size(4.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFFF7AC6)),
                        )
                    }
                }
            }
        }
    }
}
