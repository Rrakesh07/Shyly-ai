package ai.shyly.assistant.ui.assistant

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ai.shyly.assistant.agent.AgentPhase
import ai.shyly.assistant.agent.AgentRuntime
import ai.shyly.assistant.ui.components.GlassPanel

/** Live premium agent step card: thinking / seeing / acting / verifying. */
@Composable
internal fun AgentStepCard(modifier: Modifier = Modifier) {
    val state by AgentRuntime.state.collectAsState()
    AnimatedVisibility(
        visible = state.active,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
        modifier = modifier,
    ) {
        GlassPanel(Modifier.fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
            Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        when (state.phase) {
                            AgentPhase.THINKING -> "✦ Thinking"
                            AgentPhase.SEEING -> "◉ Seeing screen"
                            AgentPhase.ACTING -> "➤ Acting"
                            AgentPhase.VERIFYING -> "✓ Verifying"
                            AgentPhase.WAITING_CONFIRMATION -> "⏸ Waiting for you"
                            else -> "✦ Agent Hands"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "Step ${state.step}/${state.maxSteps}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = { AgentRuntime.requestStop() }) { Text("Stop") }
                }
                Text(
                    state.detail,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { (state.step.toFloat() / state.maxSteps).coerceIn(0.04f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (state.log.size > 1) {
                    Spacer(Modifier.height(8.dp))
                    state.log.dropLast(1).takeLast(3).forEach { line ->
                        Text(
                            "· $line",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
