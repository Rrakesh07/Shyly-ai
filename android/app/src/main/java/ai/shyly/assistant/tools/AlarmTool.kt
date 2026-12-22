package ai.shyly.assistant.tools

internal class AlarmTool(private val launcher: AlarmLauncher) : AssistantTool {
    override val name = "set_alarm"
    override val purpose = "Open the clock app to set an alarm at a specific time"
    override val schema = ToolSchema(
        listOf(
            ToolParameter(
                name = "hour",
                description = "Hour of day in 24-hour format (0-23)",
                type = ToolValueType.INTEGER,
                required = true,
            ),
            ToolParameter(
                name = "minute",
                description = "Minute (0-59)",
                type = ToolValueType.INTEGER,
                required = true,
            ),
            ToolParameter(
                name = "label",
                description = "Optional alarm label",
                type = ToolValueType.STRING,
                required = false,
                maxLength = 100,
            ),
        )
    )
    // AlarmClock.ACTION_SET_ALARM requires the manifest-declared normal
    // permission com.android.alarm.permission.SET_ALARM. It is auto-granted at
    // install time, but the pipeline still verifies it fail-closed.
    override val requiredPermissions = listOf(ToolPermission.SET_ALARM)
    override val confirmation = ConfirmationRequirement.REQUIRED
    override val riskLevel = ToolRiskLevel.LOW_RISK

    override suspend fun execute(args: ToolArguments): ToolResult {
        val hourValue = args.integer("hour") ?: return ToolResult.Failure("Missing required argument: hour")
        val minuteValue = args.integer("minute") ?: return ToolResult.Failure("Missing required argument: minute")
        // Validate in Long before narrowing: a huge JSON integer would wrap
        // through Long.toInt() and could pass a post-conversion range check.
        if (hourValue !in 0L..23L) return ToolResult.Failure("Hour must be between 0 and 23.")
        if (minuteValue !in 0L..59L) return ToolResult.Failure("Minute must be between 0 and 59.")
        val hour = hourValue.toInt()
        val minute = minuteValue.toInt()
        val label = args.text("label")?.trim()?.takeIf { it.isNotBlank() }
        if (label != null && label.length > 100) return ToolResult.Failure("Alarm label is too long.")

        if (!launcher.canOpen()) {
            return ToolResult.Failure("No clock application is available to set an alarm.")
        }
        return when (val result = launcher.open(hour, minute, label)) {
            is AlarmLauncher.AlarmResult.Accepted -> {
                val time = "%02d:%02d".format(result.hour, result.minute)
                val labelPart = result.label?.let { " with label \"$it\"" } ?: ""
                ToolResult.Success(
                    "Alarm creation request accepted by Android for $time$labelPart. " +
                        "The clock application was opened; confirm the alarm is saved in the clock app."
                )
            }
            is AlarmLauncher.AlarmResult.NotFound -> ToolResult.Failure(result.reason)
            is AlarmLauncher.AlarmResult.Failed -> ToolResult.Failure(result.reason)
        }
    }
}
