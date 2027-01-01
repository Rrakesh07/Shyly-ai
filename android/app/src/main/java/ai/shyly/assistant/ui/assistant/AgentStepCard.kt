package ai.shyly.assistant.ui.assistant

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ai.shyly.assistant.agent.AgentPhase
import ai.shyly.assistant.agent.AgentRuntime
import ai.shyly.assistant.ui.components.GlassPanel

/**
 * Shyly 5.0 live agent timeline: gradient progress, phase dots,
 * step history. Original design, fluid spring motion.
 */
@Composable
internal fun AgentStepCard(modifier: Modifier = Modifier) {
    val state by AgentRuntime.state.collectAsState()
    val haptics = LocalHapticFeedback.current
    val progress by animateFloatAsState(
        targetValue = (state.step.toFloat() / state.maxSteps).coerceIn(0.04f, 1f),
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "agent progress",
    )
    AnimatedVisibility(
        visible = state.active,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
        modifier = modifier,
    ) {
        GlassPanel(Modifier.fillMaxWidth(), contentPadding = PaddingValues(18.dp)) {
            Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(38.dp).clip(CircleShape).background(
                            Brush.linearGradient(listOf(Color(0xFF35E0FF), Color(0xFF8B5CFF), Color(0xFFFF5CA8))),
                        ),
                        contentAlignment = Alignment.Center,
                    ) { Text("✦", color = Color.White, fontWeight = FontWeight.Bold) }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            when (state.phase) {
                                AgentPhase.THINKING -> "Thinking"
                                AgentPhase.SEEING -> "Seeing screen"
                                AgentPhase.ACTING -> "Acting"
                                AgentPhase.VERIFYING -> "Verifying"
                                AgentPhase.WAITING_CONFIRMATION -> "Waiting for you"
                                AgentPhase.DONE -> "Done"
                                AgentPhase.BLOCKED -> "Stopped safely"
                                AgentPhase.STOPPED -> "Stopped"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            state.title.ifBlank { "Agent Hands" } + "  ·  Step ${state.step}/${state.maxSteps}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        AgentRuntime.requestStop()
                    }) { Text("■ Stop") }
                }
                Spacer(Modifier.height(12.dp))
                Text(state.detail, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(12.dp))
                // Gradient progress track
                Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.10f))) {
                    Box(
                        Modifier.fillMaxWidth(progress).height(8.dp).clip(RoundedCornerShape(50)).background(
                            Brush.horizontalGradient(listOf(Color(0xFF35E0FF), Color(0xFF3D7BFF), Color(0xFFFF5CA8))),
                        ),
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    listOf("Think", "See", "Act", "Verify").forEachIndexed { index, label ->
                        val activeIndex = when (state.phase) {
                            AgentPhase.THINKING, AgentPhase.WAITING_CONFIRMATION -> 0
                            AgentPhase.SEEING -> 1
                            AgentPhase.ACTING -> 2
                            else -> 3
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Canvas(Modifier.size(9.dp)) {
                                drawCircle(
                                    color = if (index <= activeIndex) Color(0xFF35E0FF) else Color.White.copy(alpha = 0.25f),
                                    center = Offset(size.width / 2, size.height / 2),
                                    radius = size.minDimension / 2,
                                )
                            }
                            Spacer(Modifier.width(5.dp))
                            Text(label, style = MaterialTheme.typography.labelSmall,
                                color = if (index <= activeIndex) MaterialTheme.colorScheme.tertiary
                                else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (state.log.size > 1) {
                    Spacer(Modifier.height(10.dp))
                    state.log.dropLast(1).takeLast(3).forEach { line ->
                        Text("✓  $line", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(vertical = 1.dp))
                    }
                }
            }
        }
    }
}
