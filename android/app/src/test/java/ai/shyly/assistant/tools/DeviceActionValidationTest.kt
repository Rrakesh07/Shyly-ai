package ai.shyly.assistant.tools

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fake executor: records dispatch, returns canned honest results. */
internal class FakeDeviceActions : DeviceActions {
    val calls = mutableListOf<String>()
    var nextResult: ActionResult = ActionResult.Success("done")

    override fun openApp(name: String): ActionResult {
        calls += "openApp:$name"; return nextResult
    }
    override fun playMedia(query: String, service: String?): ActionResult {
        calls += "playMedia:$query:$service"; return nextResult
    }
    override fun makeCall(nameOrNumber: String, directAllowed: Boolean): ActionResult {
        calls += "makeCall:$nameOrNumber:$directAllowed"; return nextResult
    }
    override fun sendMessage(contact: String, message: String, app: String?): ActionResult {
        calls += "sendMessage:$contact:$message:$app"; return nextResult
    }
    override fun deviceControl(setting: String, value: String?): ActionResult {
        calls += "deviceControl:$setting:$value"; return nextResult
    }
    override fun setAlarmOrTimer(
        hour: Int?, minute: Int?, durationSeconds: Int?, label: String?,
    ): ActionResult {
        calls += "setAlarmOrTimer:$hour:$minute:$durationSeconds:$label"; return nextResult
    }
    override fun openSettings(panel: String): ActionResult {
        calls += "openSettings:$panel"; return nextResult
    }
    override fun copyText(text: String): ActionResult {
        calls += "copyText:$text"; return nextResult
    }
    override fun shareText(text: String): ActionResult {
        calls += "shareText:$text"; return nextResult
    }
    override fun openCamera(): ActionResult {
        calls += "openCamera"; return nextResult
    }
    override fun mapsNavigate(query: String): ActionResult {
        calls += "mapsNavigate:$query"; return nextResult
    }
    override fun openWebsite(url: String): ActionResult {
        calls += "openWebsite:$url"; return nextResult
    }
    override fun mediaKey(action: String): ActionResult {
        calls += "mediaKey:$action"; return nextResult
    }
    override fun batteryInfo(): BatteryInfo = BatteryInfo(82, charging = true, health = "good", temperatureC = 31.5)
    override fun storageInfo(): StorageInfo =
        StorageInfo(totalBytes = 128L * 1024 * 1024 * 1024, freeBytes = 40L * 1024 * 1024 * 1024, usedBytes = 88L * 1024 * 1024 * 1024)
    override fun ramInfo(): RamInfo =
        RamInfo(totalBytes = 8L * 1024 * 1024 * 1024, availableBytes = 3L * 1024 * 1024 * 1024, lowMemory = false)
}

class DeviceActionValidationTest {

    @Test
    fun appAliasesResolve() {
        assertEquals("com.google.android.youtube", DeviceActionValidation.aliasPackage("yt"))
        assertEquals("com.google.android.youtube", DeviceActionValidation.aliasPackage("YouTube"))
        assertEquals(
            "com.google.android.apps.youtube.music",
            DeviceActionValidation.aliasPackage("YT Music"),
        )
        assertEquals("com.whatsapp", DeviceActionValidation.aliasPackage("whatsapp"))
        assertEquals("com.android.chrome", DeviceActionValidation.aliasPackage("chrome"))
        assertEquals("com.instagram.android", DeviceActionValidation.aliasPackage("insta"))
        assertEquals("org.telegram.messenger", DeviceActionValidation.aliasPackage("telegram"))
        assertEquals("com.spotify.music", DeviceActionValidation.aliasPackage("spotify"))
        assertNull(DeviceActionValidation.aliasPackage("some random app"))
    }

    @Test
    fun fuzzyAppMatch() {
        val labels = listOf("YouTube", "WhatsApp", "Spotify", "Chrome", "Calculator")
        assertEquals("YouTube", DeviceActionValidation.fuzzyMatch("youtube", labels))
        assertEquals("YouTube", DeviceActionValidation.fuzzyMatch("youtub", labels))
        assertEquals("WhatsApp", DeviceActionValidation.fuzzyMatch("whatsap", labels))
        assertEquals("Spotify", DeviceActionValidation.fuzzyMatch("spotfy", labels))
        assertEquals("Calculator", DeviceActionValidation.fuzzyMatch("calc", labels))
        assertNull(DeviceActionValidation.fuzzyMatch("zzzzzz", labels))
        assertNull(DeviceActionValidation.fuzzyMatch("", labels))
        assertEquals(0, DeviceActionValidation.levenshtein("abc", "abc"))
        assertEquals(1, DeviceActionValidation.levenshtein("abc", "abd"))
    }

    @Test
    fun volumeAndBrightnessClamps() {
        assertEquals(0, DeviceActionValidation.clampPercent(-5))
        assertEquals(100, DeviceActionValidation.clampPercent(150))
        assertEquals(50, DeviceActionValidation.parsePercent("50%"))
        assertEquals(100, DeviceActionValidation.parsePercent("150"))
        assertNull(DeviceActionValidation.parsePercent("up"))
        assertNull(DeviceActionValidation.parsePercent(null))

        assertEquals(0, DeviceActionValidation.volumeIndexForPercent(0, 15))
        assertEquals(8, DeviceActionValidation.volumeIndexForPercent(50, 15))
        assertEquals(15, DeviceActionValidation.volumeIndexForPercent(100, 15))
        assertEquals(15, DeviceActionValidation.volumeIndexForPercent(200, 15))
        assertEquals(53, DeviceActionValidation.percentForVolumeIndex(8, 15))

        assertEquals(10, DeviceActionValidation.brightnessValueForPercent(0))
        assertEquals(128, DeviceActionValidation.brightnessValueForPercent(50))
        assertEquals(255, DeviceActionValidation.brightnessValueForPercent(100))
    }

    @Test
    fun settingsPanelAllowlist() {
        assertEquals("wifi", DeviceActionValidation.normalizePanel("Wi-Fi"))
        assertEquals("bluetooth", DeviceActionValidation.normalizePanel("bluetooth"))
        assertEquals("data", DeviceActionValidation.normalizePanel("mobile data"))
        assertEquals("dnd", DeviceActionValidation.normalizePanel("do not disturb"))
        assertEquals("volume", DeviceActionValidation.normalizePanel("volume"))
        assertTrue(DeviceActionValidation.isAllowedSettingsPanel("battery"))
        assertNull(DeviceActionValidation.normalizePanel("airplane mode"))
        assertNull(DeviceActionValidation.normalizePanel("developer options"))
        assertFalse(DeviceActionValidation.isAllowedSettingsPanel("root"))
    }

    @Test
    fun settingServiceAndAppNormalization() {
        assertEquals("flashlight", DeviceActionValidation.normalizeSetting("torch"))
        assertEquals("wifi", DeviceActionValidation.normalizeSetting("wi-fi"))
        assertEquals("settings", DeviceActionValidation.normalizeSetting("settings"))
        assertNull(DeviceActionValidation.normalizeSetting("airplane"))

        assertEquals("youtube", DeviceActionValidation.normalizeMediaService(null))
        assertEquals("ytmusic", DeviceActionValidation.normalizeMediaService("yt music"))
        assertEquals("spotify", DeviceActionValidation.normalizeMediaService("Spotify"))
        assertNull(DeviceActionValidation.normalizeMediaService("tidal"))

        assertEquals("sms", DeviceActionValidation.normalizeMessageApp(null))
        assertEquals("whatsapp", DeviceActionValidation.normalizeMessageApp("wa"))
        assertNull(DeviceActionValidation.normalizeMessageApp("telegram"))
    }

    @Test
    fun phoneValidation() {
        assertTrue(DeviceActionValidation.isPhoneLike("+977 9812345678"))
        assertFalse(DeviceActionValidation.isPhoneLike("Rahul"))
        assertEquals("+9779812345678", DeviceActionValidation.sanitizePhone("+977 981-234-5678"))
        assertNull(DeviceActionValidation.sanitizePhone("call me"))
        assertEquals("9779812345678", DeviceActionValidation.whatsappNumber("+9779812345678"))
        assertEquals("9779812345678", DeviceActionValidation.whatsappNumber("009779812345678"))
        assertNull(DeviceActionValidation.whatsappNumber("123"))
    }

    @Test
    fun alarmTimerAndBytesValidation() {
        assertTrue(DeviceActionValidation.isValidAlarmTime(23, 59))
        assertFalse(DeviceActionValidation.isValidAlarmTime(24, 0))
        assertFalse(DeviceActionValidation.isValidAlarmTime(7, 60))
        assertEquals(1, DeviceActionValidation.clampTimerSeconds(0))
        assertEquals(86400, DeviceActionValidation.clampTimerSeconds(999999))
        assertEquals("0 B", DeviceActionValidation.formatBytes(0))
        assertEquals("1.0 KB", DeviceActionValidation.formatBytes(1024))
        assertEquals("1.5 GB", DeviceActionValidation.formatBytes(1536L * 1024 * 1024))
    }

    @Test
    fun productionRegistryWithDeviceExecutorHasSixteenTools() {
        val registry = ToolRegistry.production(
            ToolDependencies(
                launcher = FakeAppLauncher(AppLauncher.LaunchResult.NotFound("x")),
                urlOpener = FakeUrlOpener(),
                webSearch = FakeWebSearchClient(),
                weather = FakeWeatherClient(),
                translation = FakeTranslationClient(),
                dialer = FakeDialerLauncher(),
                alarm = FakeAlarmLauncher(),
                device = FakeDeviceActions(),
            )
        )
        assertEquals(16, registry.all().size)
        assertEquals(16, registry.definitions().length())
        for (name in listOf(
            "launch_app", "open_website", "get_weather", "translate_text",
            "open_dialer", "set_alarm", "open_app", "play_media", "make_call",
            "send_message", "device_control", "set_brightness", "set_timer",
            "share_text", "device_info", "quick_action",
        )) {
            assertTrue(name, registry.isAvailable(name))
        }
    }

    @Test
    fun confirmationPolicyForDeviceTools() {
        val device = FakeDeviceActions()
        val byName = deviceTools(device).associateBy { it.name }
        // Harmless actions may run without confirmation.
        for (name in listOf("open_app", "play_media", "device_control", "device_info", "quick_action")) {
            assertTrue(name, ToolSafetyPolicy.mayRunWithoutConfirmation(byName.getValue(name)))
        }
        // Consequential actions always confirm.
        for (name in listOf("make_call", "send_message", "set_brightness", "set_timer", "share_text")) {
            assertTrue(
                name,
                ToolSafetyPolicy.evaluate(byName.getValue(name)) is SafetyDecision.RequiresConfirmation,
            )
            assertFalse(name, ToolSafetyPolicy.mayRunWithoutConfirmation(byName.getValue(name)))
        }
        assertEquals(ToolRiskLevel.SENSITIVE, byName.getValue("make_call").riskLevel)
        assertEquals(ToolRiskLevel.SENSITIVE, byName.getValue("send_message").riskLevel)
    }

    @Test
    fun toolDispatchAndResultMapping() = runBlocking {
        val device = FakeDeviceActions()
        val byName = deviceTools(device).associateBy { it.name }

        fun args(tool: AssistantTool, json: JSONObject): ToolArguments =
            (tool.schema.validate(json) as ToolArgumentValidation.Valid).arguments

        val openApp = byName.getValue("open_app")
        val opened = openApp.execute(args(openApp, JSONObject().put("name", "whatsapp")))
        assertTrue(opened is ToolResult.Success)
        assertEquals(listOf("openApp:whatsapp"), device.calls)

        val call = byName.getValue("make_call")
        call.execute(args(call, JSONObject().put("target", "Rahul")))
        assertEquals("makeCall:Rahul:false", device.calls.last())

        val info = byName.getValue("device_info")
        val battery = info.execute(args(info, JSONObject().put("kind", "battery")))
        assertTrue((battery as ToolResult.Success).message.contains("82%"))

        // NeedsPermission maps to an honest failure carrying the permission.
        device.nextResult = ActionResult.NeedsPermission(
            "android.permission.WRITE_SETTINGS", "allow modify system settings",
        )
        val brightness = byName.getValue("set_brightness")
        val denied = brightness.execute(args(brightness, JSONObject().put("percent", 70)))
        assertTrue(denied is ToolResult.Failure)
        assertEquals(ToolPermission.WRITE_SETTINGS, (denied as ToolResult.Failure).needsPermission)

        // Out-of-range values fail before dispatch.
        val timer = byName.getValue("set_timer")
        val badTimer = timer.execute(args(timer, JSONObject().put("durationSeconds", 999999)))
        assertTrue(badTimer is ToolResult.Failure)
    }
}
