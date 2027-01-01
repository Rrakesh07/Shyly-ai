package ai.shyly.assistant.agent

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Live agent state for the premium step card + emergency stop flag. */
internal object AgentRuntime {
    private val _state = MutableStateFlow(AgentUiState())
    val state: StateFlow<AgentUiState> = _state.asStateFlow()

    @Volatile var stopRequested: Boolean = false
        private set

    fun begin(title: String) {
        stopRequested = false
        _state.value = AgentUiState(active = true, phase = AgentPhase.THINKING, title = title, detail = "Planning safe steps…")
    }
    fun step(phase: AgentPhase, detail: String, step: Int) {
        _state.update { it.copy(active = true, phase = phase, detail = detail, step = step, log = (it.log + detail).takeLast(8)) }
    }
    fun finish(phase: AgentPhase, detail: String) {
        _state.update { it.copy(active = false, phase = phase, detail = detail, log = (it.log + detail).takeLast(8)) }
    }
    fun requestStop() {
        stopRequested = true
        _state.update { it.copy(detail = "Stopping…") }
    }
    fun clear() { _state.value = AgentUiState() }
}
