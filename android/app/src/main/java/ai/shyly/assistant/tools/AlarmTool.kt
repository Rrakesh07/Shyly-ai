package ai.shyly.assistant.tools

internal class AlarmTool(private val launcher: AlarmLauncher) : AssistantTool {
    override val name = "set_alarm"
    override val purpose = "Set an alarm silently in the clock app (no clock screen opens; a time already past today means tomorrow)"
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
                // EXTRA_SKIP_UI sets the alarm without opening the clock
                // app; a time already past today fires tomorrow. Say so
                // plainly instead of claiming a screen opened.
                val now = java.util.Calendar.getInstance()
                val passedToday = result.hour < now.get(java.util.Calendar.HOUR_OF_DAY) ||
                    (result.hour == now.get(java.util.Calendar.HOUR_OF_DAY) &&
                        result.minute <= now.get(java.util.Calendar.MINUTE))
                val dayPart = if (passedToday) " tomorrow" else " today"
                ToolResult.Success(
                    "Alarm set for $time$dayPart$labelPart. " +
                        "It was saved silently in your clock app; you can check or change it there."
                )
            }
            is AlarmLauncher.AlarmResult.NotFound -> ToolResult.Failure(result.reason)
            is AlarmLauncher.AlarmResult.Failed -> ToolResult.Failure(result.reason)
        }
    }
}
