package ai.shyly.assistant.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import ai.shyly.assistant.agent.AgentRuntime
import ai.shyly.assistant.ui.assistant.AgentStepCard
import ai.shyly.assistant.ui.orb.LiveOrb
import ai.shyly.assistant.ui.orb.MascotMood
import ai.shyly.assistant.ui.orb.OrbSounds

/**
 * Agent tab (7.0): live full-control agentic tasks. One task box, live orb,
 * live step card, accessibility onboarding, floating arrow bubble toggle.
 * Banking/payment/OTP/password screens are always blocked by AgentSafety.
 */
@Composable
fun AgentScreen(
    accessibilityEnabled: Boolean,
    agentHandsEnabled: Boolean,
    onOpenAccessibility: () -> Unit,
    onAgentHandsChange: (Boolean) -> Unit,
    onToggleBubble: () -> Unit,
    onRunTask: (String) -> Unit,
    onStop: () -> Unit,
) {
    val runtime by AgentRuntime.state.collectAsState()
    var task by remember { mutableStateOf("") }
    val haptics = LocalHapticFeedback.current
    val mood = when {
        runtime.active -> MascotMood.CONTROLLER
        !accessibilityEnabled || !agentHandsEnabled -> MascotMood.CONFUSED
        else -> MascotMood.IDLE
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        LiveOrb(mood = mood, modifier = Modifier.size(190.dp))
        Text("Live Agent", style = MaterialTheme.typography.headlineMedium)
        Text(
            when {
                runtime.active -> runtime.detail.ifBlank { "Working on your task…" }
                !accessibilityEnabled -> "Step 1: turn on Accessibility for SHYLY AI."
                !agentHandsEnabled -> "Step 2: turn on Agent Hands."
                else -> "Ready. Tell me a task — I will tap, type and scroll for you."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        AgentStepCard()
        OutlinedTextField(
            value = task, onValueChange = { task = it },
            label = { Text("Task for Shyly") },
            placeholder = { Text("Open YouTube and play lofi song") },
            modifier = Modifier.fillMaxWidth(), minLines = 2,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = {
                    if (task.isNotBlank()) {
                        OrbSounds.click()
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onRunTask(task.trim())
                    }
                },
                modifier = Modifier.weight(1f),
                enabled = task.isNotBlank() && !runtime.active,
            ) { Text("▶ Run task") }
            OutlinedButton(
                onClick = { OrbSounds.click(); onStop() },
                modifier = Modifier.weight(1f),
                enabled = runtime.active,
            ) { Text("■ Stop") }
        }
        listOf(
            "Open YouTube and search lofi song and play first video",
            "Open WhatsApp and message Lambu: I am coming",
            "Open Settings and turn on dark mode",
        ).forEach { example ->
            OutlinedButton(onClick = { task = example }, modifier = Modifier.fillMaxWidth()) {
                Text(example)
            }
        }
        Spacer(Modifier.height(4.dp))
        Text("Setup", style = MaterialTheme.typography.titleMedium, modifier = Modifier.fillMaxWidth())
        OutlinedButton(onClick = onOpenAccessibility, modifier = Modifier.fillMaxWidth()) {
            Text(if (accessibilityEnabled) "✓ Accessibility is ON" else "1. Open Accessibility settings")
        }
        OutlinedButton(
            onClick = { onAgentHandsChange(!agentHandsEnabled) },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(if (agentHandsEnabled) "✓ Agent Hands is ON" else "2. Turn Agent Hands ON") }
        OutlinedButton(onClick = { OrbSounds.click(); onToggleBubble() }, modifier = Modifier.fillMaxWidth()) {
            Text("3. Show / hide floating arrow")
        }
        Text(
            "Floating arrow: drag it anywhere. Tap it to stop a task. " +
                "The arrow flies to each button before Shyly taps it. " +
                "Banking, payment, password and OTP screens are always blocked — " +
                "Shyly will never tap there. Send / pay / delete / call asks you first.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
