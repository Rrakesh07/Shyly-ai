package ai.shyly.assistant.tools

import org.json.JSONArray
import org.json.JSONObject

/**
 * Declarative device capabilities. Step 1 ships the registry and orchestration
 * only: no concrete device action is registered here yet. Step 2 adds tools by
 * passing real implementations to [ToolRegistry]; until then the registry is
 * empty and requests carry no `tools` field.
 *
 * A tool receives only [ToolArguments] that already passed its [ToolSchema].
 * Execution is guarded by permission checks, confirmation and a timeout in
 * [ToolPipeline]. Results are reported honestly; a failure never becomes a
 * success.
 *
 * Safety classification is fail-closed. Every tool must declare a
 * [ToolRiskLevel]. A tool whose risk is [ToolRiskLevel.UNKNOWN] (or which
 * declares no meaningful classification) cannot be registered at all. Only an
 * explicitly [ToolRiskLevel.LOW_RISK] tool with no Android permissions and
 * [ConfirmationRequirement.NONE] may execute without user confirmation; see
 * [ToolSafetyPolicy]. `OPTIONAL` confirmation is never a bypass: it is treated
 * exactly like `REQUIRED`.
 */
internal enum class ConfirmationRequirement { NONE, OPTIONAL, REQUIRED }

internal enum class ToolRiskLevel {
    /** Read-only or trivially reversible; may run without confirmation only under the full [ToolSafetyPolicy] rules. */
    LOW_RISK,

    /** Sensitive or consequential (writes, sends, dials, deletes, purchases...). Always needs confirmation. */
    SENSITIVE,

    /** Not classified. Registration is rejected; execution is impossible. */
    UNKNOWN,
}

internal enum class ToolPermission {
    NONE,
    MICROPHONE,
    CALL_PHONE,
    READ_CONTACTS,
    READ_EXTERNAL_STORAGE,
    WRITE_EXTERNAL_STORAGE,
    SET_ALARM,

    /** Special "modify system settings" grant (Settings.System.canWrite), not a runtime permission. */
    WRITE_SETTINGS,
}

internal interface AssistantTool {
    val name: String
    val purpose: String
    val schema: ToolSchema
    val requiredPermissions: List<ToolPermission>
    val confirmation: ConfirmationRequirement

    /** Explicit risk classification. There is deliberately no default: every tool must be classified. */
    val riskLevel: ToolRiskLevel

    suspend fun execute(args: ToolArguments): ToolResult

    /** Human-readable confirmation details; null uses the raw arguments. */
    fun confirmationDetails(args: ToolArguments): String? = null
}

/** Fail-closed decision computed from a tool's declared classification. */
internal sealed interface SafetyDecision {
    /** The one case allowed to run with no confirmation: LOW_RISK + NONE confirmation + no real permissions. */
    object AllowWithoutConfirmation : SafetyDecision

    /** Confirmation must be obtained (and granted) before execution. */
    data class RequiresConfirmation(val reason: String) : SafetyDecision

    /** The tool must never execute. */
    data class Rejected(val reason: String) : SafetyDecision
}

/**
 * The single place that decides whether confirmation is needed.
 *
 * Rules (first match wins):
 * 1. UNKNOWN risk -> Rejected.
 * 2. SENSITIVE risk -> RequiresConfirmation, whatever the tool declares.
 * 3. LOW_RISK + REQUIRED confirmation -> RequiresConfirmation.
 * 4. LOW_RISK + OPTIONAL confirmation -> RequiresConfirmation (OPTIONAL never bypasses).
 * 5. LOW_RISK + any real (non-NONE) permission -> RequiresConfirmation.
 * 6. LOW_RISK + NONE confirmation + no real permissions -> AllowWithoutConfirmation.
 */
internal object ToolSafetyPolicy {
    fun evaluate(tool: AssistantTool): SafetyDecision {
        if (tool.riskLevel == ToolRiskLevel.UNKNOWN) {
            return SafetyDecision.Rejected("That action isn't classified safely enough to run.")
        }
        if (tool.riskLevel == ToolRiskLevel.SENSITIVE) {
            return SafetyDecision.RequiresConfirmation("Sensitive actions always need confirmation.")
        }
        // LOW_RISK from here on.
        if (tool.confirmation == ConfirmationRequirement.REQUIRED) {
            return SafetyDecision.RequiresConfirmation("This action requires confirmation.")
        }
        if (tool.confirmation == ConfirmationRequirement.OPTIONAL) {
            return SafetyDecision.RequiresConfirmation("Optional confirmation does not skip confirmation for this action.")
        }
        val realPermissions = tool.requiredPermissions.filter { it != ToolPermission.NONE }
        if (realPermissions.isNotEmpty()) {
            return SafetyDecision.RequiresConfirmation("Actions that need a device permission need confirmation.")
        }
        return SafetyDecision.AllowWithoutConfirmation
    }

    /** True only for the single explicitly-classified low-risk shape. */
    fun mayRunWithoutConfirmation(tool: AssistantTool): Boolean =
        evaluate(tool) is SafetyDecision.AllowWithoutConfirmation
}

internal sealed interface ToolResult {
    data class Success(val message: String, val speakableSummary: String = message) : ToolResult
    data class Failure(val message: String, val needsPermission: ToolPermission? = null) : ToolResult

    /** A tool must never use this as a substitute for the pipeline's own gate. */
    object NeedsConfirmation : ToolResult
}

internal sealed interface ToolPreparation {
    data class Ready(
        val tool: AssistantTool,
        val call: ToolCallRequest,
        val arguments: ToolArguments,
    ) : ToolPreparation

    data class Rejected(val call: ToolCallRequest, val reason: String) : ToolPreparation
}

/**
 * Launches an explicitly requested installed application.
 *
 * The package name must be a well-formed Android package identifier. The real
 * launch is delegated to [AppLauncher] so this tool can be unit-tested without
 * the Android framework. Production wires [AndroidAppLauncher], which resolves a
 * MAIN/LAUNCHER intent via PackageManager and calls Context.startActivity().
 */
internal class LaunchAppTool(private val launcher: AppLauncher) : AssistantTool {
    override val name = "launch_app"
    override val purpose = "Launch an installed application by package name"
    override val schema = ToolSchema(
        listOf(
            ToolParameter(
                name = "packageName",
                description = "The Android package name of the application to launch (for example com.example.app)",
                type = ToolValueType.STRING,
                required = true,
                maxLength = 128,
            )
        )
    )
    override val requiredPermissions = listOf(ToolPermission.NONE)
    override val confirmation = ConfirmationRequirement.REQUIRED
    override val riskLevel = ToolRiskLevel.LOW_RISK

    override fun confirmationDetails(args: ToolArguments): String? {
        val packageName = args.text("packageName")?.trim().orEmpty()
        if (packageName.isEmpty()) return null
        // Show the app's real name so the user approves what they asked for,
        // not an opaque package id.
        val label = launcher.appLabel(packageName)
        return if (label != null) "App: $label\nPackage: $packageName"
        else "App package: $packageName (app name could not be verified)"
    }

    override suspend fun execute(args: ToolArguments): ToolResult {
        val packageName = args.text("packageName")?.trim()
            ?: return ToolResult.Failure("Missing required argument: packageName")
        if (!isValidPackageName(packageName)) {
            return ToolResult.Failure("Invalid package name.")
        }
        return when (val result = launcher.launch(packageName)) {
            is AppLauncher.LaunchResult.Accepted ->
                ToolResult.Success("Launch request accepted for $packageName.")
            is AppLauncher.LaunchResult.NotFound ->
                ToolResult.Failure("Application not found or has no launchable activity: $packageName.")
            is AppLauncher.LaunchResult.Failed ->
                ToolResult.Failure(result.reason)
        }
    }

    companion object {
        private val PACKAGE_NAME_PATTERN =
            Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")

        fun isValidPackageName(value: String): Boolean =
            value.length in 3..128 && PACKAGE_NAME_PATTERN.matches(value)
    }
}

/**
 * Opens an explicitly confirmed website URL in the user's browser.
 *
 * Only http/https URLs with a valid host are accepted. The real intent
 * resolution and startActivity() call are delegated to [UrlOpener] so this
 * tool can be unit-tested without the Android framework.
 */
internal class OpenWebsiteTool(private val opener: UrlOpener) : AssistantTool {
    override val name = "open_website"
    override val purpose = "Open a website URL in the browser"
    override val schema = ToolSchema(
        listOf(
            ToolParameter(
                name = "url",
                description = "The HTTP or HTTPS website URL to open (for example https://example.com)",
                type = ToolValueType.STRING,
                required = true,
                maxLength = 512,
            )
        )
    )
    override val requiredPermissions = listOf(ToolPermission.NONE)
    override val confirmation = ConfirmationRequirement.REQUIRED
    override val riskLevel = ToolRiskLevel.LOW_RISK

    override suspend fun execute(args: ToolArguments): ToolResult {
        val raw = args.text("url")?.trim()
            ?: return ToolResult.Failure("Missing required argument: url")
        val url = normalizeAndValidateUrl(raw)
            ?: return ToolResult.Failure("Invalid website URL. Only http or https URLs with a valid host are allowed.")
        if (!opener.canOpen(url)) {
            return ToolResult.Failure("No application can open that website URL.")
        }
        return when (val result = opener.open(url)) {
            is UrlOpener.OpenResult.Accepted ->
                ToolResult.Success("Website open request accepted for $url.")
            is UrlOpener.OpenResult.NotFound ->
                ToolResult.Failure("No application can open that website URL.")
            is UrlOpener.OpenResult.Failed ->
                ToolResult.Failure(result.reason)
        }
    }

    companion object {
        private val ALLOWED_SCHEMES = setOf("http", "https")

        fun normalizeAndValidateUrl(raw: String): String? {
            if (raw.isBlank() || raw.length > 512) return null
            if (raw.any { it.isWhitespace() } || raw.any { it == '\u0000' || it.isISOControl() }) return null
            val uri = try {
                java.net.URI(raw)
            } catch (_: Exception) {
                return null
            }
            val scheme = uri.scheme?.lowercase() ?: return null
            if (scheme !in ALLOWED_SCHEMES) return null
            val host = uri.host?.trim().orEmpty()
            if (host.isBlank()) return null
            if (host.contains("..")) return null
            // Reject userinfo and suspicious authority forms.
            if (!uri.rawUserInfo.isNullOrBlank()) return null
            val port = uri.port
            if (port != -1 && port !in 1..65535) return null
            // Disallow backslashes which can confuse parsers/handlers.
            if (raw.contains('\\')) return null
            return uri.toString()
        }
    }
}

/**
 * Explicit registry. Names are case-sensitive so the exact string declared to
 * the gateway is the only string that can execute. Duplicate or malformed
 * registrations fail immediately at construction, as does any tool without an
 * explicit, sufficient safety classification.
 */
internal class ToolRegistry(tools: List<AssistantTool>) {
    private val ordered: List<AssistantTool>
    private val byName: Map<String, AssistantTool>

    init {
        require(tools.size <= MAX_TOOLS) { "Too many registered tools." }
        val seen = HashSet<String>()
        for (tool in tools) {
            require(TOOL_NAME_PATTERN.matches(tool.name)) { "Invalid tool name." }
            require(tool.purpose.isNotBlank() && tool.purpose.length <= MAX_PURPOSE_LENGTH) {
                "Every tool needs a short purpose."
            }
            require(tool.requiredPermissions.distinct().size == tool.requiredPermissions.size) {
                "Duplicate permission on a tool."
            }
            require(tool.riskLevel != ToolRiskLevel.UNKNOWN) {
                "Every tool needs an explicit safety classification."
            }
            require(seen.add(tool.name)) { "Duplicate tool registration." }
        }
        ordered = tools.toList()
        byName = ordered.associateBy { it.name }
    }

    fun all(): List<AssistantTool> = ordered

    fun find(name: String): AssistantTool? = byName[name]

    fun isAvailable(name: String): Boolean = byName.containsKey(name)

    /** Gateway-shaped definitions. Empty when no real tools are registered. */
    fun definitions(): JSONArray = JSONArray().apply {
        for (tool in ordered) {
            put(JSONObject()
                .put("type", "function")
                .put("function", JSONObject()
                    .put("name", tool.name)
                    .put("description", tool.purpose)
                    .put("parameters", tool.schema.parametersJson())))
        }
    }

    /**
     * Full pre-execution gate: id shape, exact registration, then typed schema.
     * A rejected call must never be echoed to the gateway or executed.
     */
    fun prepare(call: ToolCallRequest): ToolPreparation {
        if (!TOOL_CALL_ID_PATTERN.matches(call.id)) {
            return ToolPreparation.Rejected(call, "The action reference was malformed.")
        }
        if (call.arguments.toString().toByteArray(Charsets.UTF_8).size > MAX_ARGUMENTS_BYTES) {
            return ToolPreparation.Rejected(call, "The action arguments were too large.")
        }
        val tool = byName[call.name]
            ?: return ToolPreparation.Rejected(call, "That action isn't available.")
        return when (val validation = tool.schema.validate(call.arguments)) {
            is ToolArgumentValidation.Valid -> ToolPreparation.Ready(tool, call, validation.arguments)
            is ToolArgumentValidation.Invalid -> ToolPreparation.Rejected(call, validation.reason)
        }
    }

    companion object {
        const val MAX_TOOLS = 16
        const val MAX_PURPOSE_LENGTH = 1024
        const val MAX_ARGUMENTS_BYTES = 8192

        /**
         * Production registry. Real capabilities are registered here as they are
         * implemented. Dependencies are required for execution; tests may pass fakes.
         */
        fun production(deps: ToolDependencies): ToolRegistry = ToolRegistry(
            buildList {
                add(LaunchAppTool(deps.launcher))
                add(OpenWebsiteTool(deps.urlOpener))
                // web_search is intentionally NOT registered: no genuine
                // search provider is configured yet, so the model must not
                // be offered a tool that can only fail. Re-add
                // WebSearchTool(deps.webSearch) once a provider is approved.
                add(WeatherTool(deps.weather))
                add(TranslationTool(deps.translation))
                add(DialerTool(deps.dialer))
                add(AlarmTool(deps.alarm))
                // Device tools (open_app, play_media, make_call, send_message,
                // device_control, set_brightness, set_timer, share_text,
                // device_info, quick_action) register only with a real
                // executor, so tests without one keep the original six tools.
                // Total with device tools: 16, exactly MAX_TOOLS.
                deps.device?.let { addAll(deviceTools(it)) }
            }
        )
    }
}

/** Dependencies for production tool wiring. Tests may supply fakes. */
internal data class ToolDependencies(
    val launcher: AppLauncher,
    val urlOpener: UrlOpener,
    val webSearch: WebSearchClient,
    val weather: WeatherClient,
    val translation: TranslationClient,
    val dialer: DialerLauncher,
    val alarm: AlarmLauncher,
    /** Real device executor; null in tests that do not exercise device tools. */
    val device: DeviceActions? = null,
)

internal fun permissionMessage(tool: AssistantTool, permission: ToolPermission): String = when (permission) {
    ToolPermission.MICROPHONE -> "Microphone permission is needed before I can do that."
    ToolPermission.CALL_PHONE -> "Phone permission is needed before I can dial."
    ToolPermission.READ_CONTACTS -> "Contacts permission is needed to look up that person."
    ToolPermission.READ_EXTERNAL_STORAGE -> "Storage permission is needed to read that file."
    ToolPermission.WRITE_EXTERNAL_STORAGE -> "Storage permission is needed to save that file."
    ToolPermission.SET_ALARM -> "Alarm permission is needed before I can set one."
    ToolPermission.WRITE_SETTINGS -> "The special modify-system-settings permission is needed before I can do that."
    ToolPermission.NONE -> "Permission is needed before I can ${tool.purpose.lowercase()}."
}
