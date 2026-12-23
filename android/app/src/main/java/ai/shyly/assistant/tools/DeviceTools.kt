package ai.shyly.assistant.tools

/**
 * Model-facing device tools, dispatched to [DeviceActions].
 *
 * Confirmation policy (enforced by [ToolSafetyPolicy] + [ToolPipeline]):
 * - Harmless, reversible actions run without confirmation: open_app,
 *   play_media, device_control, device_info, quick_action
 *   (LOW_RISK + ConfirmationRequirement.NONE + no declared permission).
 * - Consequential actions always confirm: make_call and send_message are
 *   SENSITIVE; set_brightness, set_timer and share_text declare REQUIRED.
 *   set_timer also declares SET_ALARM, matching set_alarm.
 * - Permissions that only some argument shapes need (READ_CONTACTS for a
 *   contact name, CALL_PHONE for a direct call, WRITE_SETTINGS for
 *   brightness) are checked inside the executor, which degrades honestly
 *   (dialer instead of direct call) or returns NeedsPermission, instead of
 *   the pipeline blocking every shape of the tool up front.
 */
internal fun deviceTools(device: DeviceActions): List<AssistantTool> = listOf(
    OpenAppTool(device),
    PlayMediaTool(device),
    MakeCallTool(device),
    SendMessageTool(device),
    DeviceControlTool(device),
    SetBrightnessTool(device),
    SetTimerTool(device),
    ShareTextTool(device),
    DeviceInfoTool(device),
    QuickActionTool(device),
)

/** Maps an executor result onto the pipeline's result type, honestly. */
internal fun ActionResult.toToolResult(): ToolResult = when (this) {
    is ActionResult.Success -> ToolResult.Success(message)
    is ActionResult.Error -> ToolResult.Failure(message)
    is ActionResult.NeedsPermission -> ToolResult.Failure(
        message,
        needsPermission = when (permission) {
            "android.permission.READ_CONTACTS" -> ToolPermission.READ_CONTACTS
            "android.permission.CALL_PHONE" -> ToolPermission.CALL_PHONE
            "android.permission.WRITE_SETTINGS" -> ToolPermission.WRITE_SETTINGS
            "com.android.alarm.permission.SET_ALARM" -> ToolPermission.SET_ALARM
            else -> null
        },
    )
    // The pipeline gate confirms before execute(); if an executor ever
    // reports this, the action did not run.
    is ActionResult.NeedsConfirmation -> ToolResult.NeedsConfirmation
}

internal class OpenAppTool(private val device: DeviceActions) : AssistantTool {
    override val name = "open_app"
    override val purpose =
        "Open an installed app by name or nickname (for example YouTube, yt, WhatsApp, Spotify, Chrome)"
    override val schema = ToolSchema(
        listOf(
            ToolParameter(
                name = "name",
                description = "App name or nickname as the user said it (for example whatsapp or yt music)",
                type = ToolValueType.STRING,
                required = true,
                maxLength = 80,
            )
        )
    )
    override val requiredPermissions = listOf(ToolPermission.NONE)
    override val confirmation = ConfirmationRequirement.NONE
    override val riskLevel = ToolRiskLevel.LOW_RISK

    override suspend fun execute(args: ToolArguments): ToolResult {
        val appName = args.text("name")?.trim().orEmpty()
        if (appName.isEmpty()) return ToolResult.Failure("Missing required argument: name")
        return device.openApp(appName).toToolResult()
    }
}

internal class PlayMediaTool(private val device: DeviceActions) : AssistantTool {
    override val name = "play_media"
    override val purpose =
        "Play or search for a song or video on YouTube, YouTube Music or Spotify"
    override val schema = ToolSchema(
        listOf(
            ToolParameter(
                name = "query",
                description = "Song, video or search text to play",
                type = ToolValueType.STRING,
                required = true,
                maxLength = 200,
            ),
            ToolParameter(
                name = "service",
                description = "Service: youtube, ytmusic or spotify (default youtube)",
                type = ToolValueType.STRING,
                required = false,
                maxLength = 20,
            ),
        )
    )
    override val requiredPermissions = listOf(ToolPermission.NONE)
    override val confirmation = ConfirmationRequirement.NONE
    override val riskLevel = ToolRiskLevel.LOW_RISK

    override suspend fun execute(args: ToolArguments): ToolResult {
        val query = args.text("query")?.trim().orEmpty()
        if (query.isEmpty()) return ToolResult.Failure("Missing required argument: query")
        return device.playMedia(query, args.text("service")?.trim()).toToolResult()
    }
}

internal class MakeCallTool(private val device: DeviceActions) : AssistantTool {
    override val name = "make_call"
    override val purpose =
        "Call a contact by name or a phone number; direct=true places the call, otherwise the dialer opens prefilled"
    override val schema = ToolSchema(
        listOf(
            ToolParameter(
                name = "target",
                description = "Contact name or phone number to call; never invent a number",
                type = ToolValueType.STRING,
                required = true,
                maxLength = 80,
            ),
            ToolParameter(
                name = "direct",
                description = "True only when the user explicitly asked to place the call directly",
                type = ToolValueType.BOOLEAN,
                required = false,
            ),
        )
    )
    override val requiredPermissions = listOf(ToolPermission.NONE)
    override val confirmation = ConfirmationRequirement.REQUIRED
    override val riskLevel = ToolRiskLevel.SENSITIVE

    override fun confirmationDetails(args: ToolArguments): String {
        val target = args.text("target")?.trim().orEmpty()
        return if (args.boolean("direct") == true) {
            "Call $target directly? This places the call."
        } else {
            "Open the dialer for $target? The call is not placed until you tap call."
        }
    }

    override suspend fun execute(args: ToolArguments): ToolResult {
        val target = args.text("target")?.trim().orEmpty()
        if (target.isEmpty()) return ToolResult.Failure("Missing required argument: target")
        return device.makeCall(target, directAllowed = args.boolean("direct") == true)
            .toToolResult()
    }
}

internal class SendMessageTool(private val device: DeviceActions) : AssistantTool {
    override val name = "send_message"
    override val purpose =
        "Open an SMS or WhatsApp message to a contact or number with the text ready; the user taps send"
    override val schema = ToolSchema(
        listOf(
            ToolParameter(
                name = "contact",
                description = "Contact name or phone number; never invent a number",
                type = ToolValueType.STRING,
                required = true,
                maxLength = 80,
            ),
            ToolParameter(
                name = "message",
                description = "Exact message text the user asked to send",
                type = ToolValueType.STRING,
                required = true,
                maxLength = 512,
            ),
            ToolParameter(
                name = "app",
                description = "App: sms or whatsapp (default sms)",
                type = ToolValueType.STRING,
                required = false,
                maxLength = 20,
            ),
        )
    )
    override val requiredPermissions = listOf(ToolPermission.NONE)
    override val confirmation = ConfirmationRequirement.REQUIRED
    override val riskLevel = ToolRiskLevel.SENSITIVE

    override fun confirmationDetails(args: ToolArguments): String {
        val contact = args.text("contact")?.trim().orEmpty()
        val app = args.text("app")?.trim()?.ifEmpty { "sms" } ?: "sms"
        val message = args.text("message")?.trim().orEmpty()
        return "Open $app message to $contact?\nMessage: $message\nYou will tap send to deliver it."
    }

    override suspend fun execute(args: ToolArguments): ToolResult {
        val contact = args.text("contact")?.trim().orEmpty()
        val message = args.text("message")?.trim().orEmpty()
        if (contact.isEmpty()) return ToolResult.Failure("Missing required argument: contact")
        if (message.isEmpty()) return ToolResult.Failure("Missing required argument: message")
        return device.sendMessage(contact, message, args.text("app")?.trim()).toToolResult()
    }
}

internal class DeviceControlTool(private val device: DeviceActions) : AssistantTool {
    override val name = "device_control"
    override val purpose =
        "Control flashlight, volume, brightness steps, media keys, or open Wi-Fi/Bluetooth/data/DND/volume panels"
    override val schema = ToolSchema(
        listOf(
            ToolParameter(
                name = "setting",
                description = "Setting: flashlight, volume, brightness, wifi, bluetooth, data, dnd, media, battery or settings",
                type = ToolValueType.STRING,
                required = true,
                maxLength = 40,
            ),
            ToolParameter(
                name = "value",
                description = "Value: on/off/toggle, up/down/mute/unmute, a percent, play/pause/next/previous, or open",
                type = ToolValueType.STRING,
                required = false,
                maxLength = 40,
            ),
        )
    )
    override val requiredPermissions = listOf(ToolPermission.NONE)
    override val confirmation = ConfirmationRequirement.NONE
    override val riskLevel = ToolRiskLevel.LOW_RISK

    override suspend fun execute(args: ToolArguments): ToolResult {
        val setting = args.text("setting")?.trim().orEmpty()
        if (setting.isEmpty()) return ToolResult.Failure("Missing required argument: setting")
        return device.deviceControl(setting, args.text("value")?.trim()).toToolResult()
    }
}

internal class SetBrightnessTool(private val device: DeviceActions) : AssistantTool {
    override val name = "set_brightness"
    override val purpose =
        "Set screen brightness to a percent; needs the special modify-system-settings permission"
    override val schema = ToolSchema(
        listOf(
            ToolParameter(
                name = "percent",
                description = "Brightness percent from 0 to 100",
                type = ToolValueType.INTEGER,
                required = true,
            )
        )
    )
    override val requiredPermissions = listOf(ToolPermission.NONE)
    override val confirmation = ConfirmationRequirement.REQUIRED
    override val riskLevel = ToolRiskLevel.LOW_RISK

    override fun confirmationDetails(args: ToolArguments): String =
        "Set brightness to ${args.integer("percent")} percent?"

    override suspend fun execute(args: ToolArguments): ToolResult {
        val percent = args.integer("percent")
            ?: return ToolResult.Failure("Missing required argument: percent")
        if (percent !in 0L..100L) return ToolResult.Failure("Brightness percent must be 0 to 100.")
        return device.deviceControl("brightness", percent.toString()).toToolResult()
    }
}

internal class SetTimerTool(private val device: DeviceActions) : AssistantTool {
    override val name = "set_timer"
    override val purpose = "Set a countdown timer in the clock app"
    override val schema = ToolSchema(
        listOf(
            ToolParameter(
                name = "durationSeconds",
                description = "Timer length in seconds (1 to 86400)",
                type = ToolValueType.INTEGER,
                required = true,
            ),
            ToolParameter(
                name = "label",
                description = "Optional timer label",
                type = ToolValueType.STRING,
                required = false,
                maxLength = 100,
            ),
        )
    )
    override val requiredPermissions = listOf(ToolPermission.SET_ALARM)
    override val confirmation = ConfirmationRequirement.REQUIRED
    override val riskLevel = ToolRiskLevel.LOW_RISK

    override suspend fun execute(args: ToolArguments): ToolResult {
        val seconds = args.integer("durationSeconds")
            ?: return ToolResult.Failure("Missing required argument: durationSeconds")
        if (seconds !in 1L..DeviceActionValidation.MAX_TIMER_SECONDS.toLong()) {
            return ToolResult.Failure("Timer must be between 1 second and 24 hours.")
        }
        return device.setAlarmOrTimer(
            durationSeconds = seconds.toInt(),
            label = args.text("label")?.trim(),
        ).toToolResult()
    }
}

internal class ShareTextTool(private val device: DeviceActions) : AssistantTool {
    override val name = "share_text"
    override val purpose = "Open the Android share sheet with text ready to share"
    override val schema = ToolSchema(
        listOf(
            ToolParameter(
                name = "text",
                description = "Exact text to share",
                type = ToolValueType.STRING,
                required = true,
                maxLength = 512,
            )
        )
    )
    override val requiredPermissions = listOf(ToolPermission.NONE)
    override val confirmation = ConfirmationRequirement.REQUIRED
    override val riskLevel = ToolRiskLevel.LOW_RISK

    override fun confirmationDetails(args: ToolArguments): String =
        "Share this text?\n${args.text("text")?.trim().orEmpty()}"

    override suspend fun execute(args: ToolArguments): ToolResult {
        val text = args.text("text")?.trim().orEmpty()
        if (text.isEmpty()) return ToolResult.Failure("Missing required argument: text")
        return device.shareText(text).toToolResult()
    }
}

internal class DeviceInfoTool(private val device: DeviceActions) : AssistantTool {
    override val name = "device_info"
    override val purpose = "Read real battery, storage or RAM status from the device"
    override val schema = ToolSchema(
        listOf(
            ToolParameter(
                name = "kind",
                description = "Info kind: battery, storage or ram",
                type = ToolValueType.STRING,
                required = true,
                maxLength = 20,
            )
        )
    )
    override val requiredPermissions = listOf(ToolPermission.NONE)
    override val confirmation = ConfirmationRequirement.NONE
    override val riskLevel = ToolRiskLevel.LOW_RISK

    override suspend fun execute(args: ToolArguments): ToolResult {
        return when (args.text("kind")?.trim()?.lowercase()) {
            "battery" -> {
                val info = device.batteryInfo()
                val percent = info.percent
                    ?: return ToolResult.Failure("I couldn't read the battery level.")
                val charging = if (info.charging) ", charging" else ", not charging"
                val temperature = info.temperatureC?.let { ", %.1f°C".format(it) }.orEmpty()
                ToolResult.Success("Battery is at $percent%$charging (health: ${info.health}$temperature).")
            }
            "storage" -> {
                val info = device.storageInfo()
                if (info.totalBytes <= 0) return ToolResult.Failure("I couldn't read storage.")
                ToolResult.Success(
                    "Storage: ${DeviceActionValidation.formatBytes(info.freeBytes)} free of " +
                        "${DeviceActionValidation.formatBytes(info.totalBytes)} " +
                        "(${DeviceActionValidation.formatBytes(info.usedBytes)} used)."
                )
            }
            "ram", "memory" -> {
                val info = device.ramInfo()
                if (info.totalBytes <= 0) return ToolResult.Failure("I couldn't read RAM.")
                val low = if (info.lowMemory) " The system reports low memory." else ""
                ToolResult.Success(
                    "RAM: ${DeviceActionValidation.formatBytes(info.availableBytes)} available of " +
                        "${DeviceActionValidation.formatBytes(info.totalBytes)}.$low"
                )
            }
            else -> ToolResult.Failure("Info kind must be battery, storage or ram.")
        }
    }
}

internal class QuickActionTool(private val device: DeviceActions) : AssistantTool {
    override val name = "quick_action"
    override val purpose =
        "Open the camera, navigate in maps to a place, or copy text to the clipboard"
    override val schema = ToolSchema(
        listOf(
            ToolParameter(
                name = "action",
                description = "Action: camera, navigate or copy",
                type = ToolValueType.STRING,
                required = true,
                maxLength = 20,
            ),
            ToolParameter(
                name = "value",
                description = "Place for navigate, or exact text for copy; not needed for camera",
                type = ToolValueType.STRING,
                required = false,
                maxLength = 512,
            ),
        )
    )
    override val requiredPermissions = listOf(ToolPermission.NONE)
    override val confirmation = ConfirmationRequirement.NONE
    override val riskLevel = ToolRiskLevel.LOW_RISK

    override suspend fun execute(args: ToolArguments): ToolResult {
        val value = args.text("value")?.trim().orEmpty()
        return when (args.text("action")?.trim()?.lowercase()) {
            "camera" -> device.openCamera().toToolResult()
            "navigate" -> if (value.isEmpty()) {
                ToolResult.Failure("Missing required argument: value (place)")
            } else {
                device.mapsNavigate(value).toToolResult()
            }
            "copy" -> if (value.isEmpty()) {
                ToolResult.Failure("Missing required argument: value (text)")
            } else {
                device.copyText(value).toToolResult()
            }
            else -> ToolResult.Failure("Action must be camera, navigate or copy.")
        }
    }
}
