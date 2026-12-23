package ai.shyly.assistant.tools

import android.Manifest
import android.app.ActivityManager
import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.os.SystemClock
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.view.KeyEvent
import kotlin.math.roundToInt

/**
 * Result of one on-device action.
 *
 * [NeedsConfirmation] is part of the contract for callers that run actions
 * outside [ToolPipeline] (for example a locally parsed command): the caller
 * must obtain confirmation first and only then call the executor. The
 * executor itself never asks for confirmation and never returns
 * [NeedsConfirmation]; by the time it runs, confirmation has already happened
 * (the pipeline gate for model-proposed calls, the caller for local ones).
 * [NeedsPermission.permission] is the Android permission string that is
 * missing (for brightness this is the special write-settings grant,
 * `android.permission.WRITE_SETTINGS`, which is not a runtime permission).
 */
internal sealed interface ActionResult {
    data class Success(val message: String) : ActionResult
    data class NeedsPermission(val permission: String, val message: String) : ActionResult
    data class NeedsConfirmation(val actionId: String, val message: String) : ActionResult
    data class Error(val message: String) : ActionResult
}

/** Real values read from the device; null fields mean Android did not report them. */
internal data class BatteryInfo(
    val percent: Int?,
    val charging: Boolean,
    val health: String,
    val temperatureC: Double?,
)

internal data class StorageInfo(
    val totalBytes: Long,
    val freeBytes: Long,
    val usedBytes: Long,
)

internal data class RamInfo(
    val totalBytes: Long,
    val availableBytes: Long,
    val lowMemory: Boolean,
)

/**
 * The device-action surface the tool wrappers dispatch to. Production uses
 * [DeviceActionExecutor]; unit tests use a fake, so no Android framework is
 * needed to verify tool schemas, confirmation policy and dispatch.
 */
internal interface DeviceActions {
    fun openApp(name: String): ActionResult
    fun playMedia(query: String, service: String? = null): ActionResult
    fun makeCall(nameOrNumber: String, directAllowed: Boolean): ActionResult
    fun sendMessage(contact: String, message: String, app: String? = null): ActionResult
    fun deviceControl(setting: String, value: String? = null): ActionResult
    fun setAlarmOrTimer(
        hour: Int? = null,
        minute: Int? = null,
        durationSeconds: Int? = null,
        label: String? = null,
    ): ActionResult
    fun openSettings(panel: String): ActionResult
    fun copyText(text: String): ActionResult
    fun shareText(text: String): ActionResult
    fun openCamera(): ActionResult
    fun mapsNavigate(query: String): ActionResult
    fun openWebsite(url: String): ActionResult
    fun mediaKey(action: String): ActionResult
    fun batteryInfo(): BatteryInfo
    fun storageInfo(): StorageInfo
    fun ramInfo(): RamInfo
}

/**
 * Pure validation/normalisation helpers for device actions. No Android
 * dependencies, so these are unit-tested directly.
 */
internal object DeviceActionValidation {
    /** Well-known app aliases -> package name. Keys are [normalizeAppKey] output. */
    val APP_ALIASES: Map<String, String> = mapOf(
        "yt" to "com.google.android.youtube",
        "youtube" to "com.google.android.youtube",
        "ytmusic" to "com.google.android.apps.youtube.music",
        "youtubemusic" to "com.google.android.apps.youtube.music",
        "spotify" to "com.spotify.music",
        "whatsapp" to "com.whatsapp",
        "wa" to "com.whatsapp",
        "chrome" to "com.android.chrome",
        "googlechrome" to "com.android.chrome",
        "instagram" to "com.instagram.android",
        "insta" to "com.instagram.android",
        "telegram" to "org.telegram.messenger",
        "gmail" to "com.google.android.gm",
        "maps" to "com.google.android.apps.maps",
        "googlemaps" to "com.google.android.apps.maps",
        "facebook" to "com.facebook.katana",
        "fb" to "com.facebook.katana",
        "messenger" to "com.facebook.orca",
        "twitter" to "com.twitter.android",
        "x" to "com.twitter.android",
        "tiktok" to "com.zhiliaoapp.musically",
        "netflix" to "com.netflix.mediaclient",
        "amazon" to "com.amazon.mShop.android.shopping",
        "playstore" to "com.android.vending",
        "googleplay" to "com.android.vending",
        "photos" to "com.google.android.apps.photos",
        "gallery" to "com.google.android.apps.photos",
    )

    /** Settings panels the assistant may open. Anything else is rejected. */
    val SETTINGS_PANELS: Set<String> = setOf(
        "wifi", "bluetooth", "data", "dnd", "volume", "brightness",
        "battery", "sound", "apps", "location", "accessibility", "main",
    )

    const val MAX_TIMER_SECONDS = 24 * 60 * 60

    /** Lowercase, letters/digits only: "YT Music" -> "ytmusic", "You-Tube" -> "youtube". */
    fun normalizeAppKey(name: String): String =
        name.lowercase().filter { it.isLetterOrDigit() }

    fun aliasPackage(name: String): String? = APP_ALIASES[normalizeAppKey(name)]

    /**
     * Best fuzzy match for [query] among [candidates] (app labels), or null.
     * Exact normalised match wins, then prefix, then substring, then a small
     * edit distance. Deterministic: ties keep the earliest candidate.
     */
    fun fuzzyMatch(query: String, candidates: List<String>): String? {
        val q = normalizeAppKey(query)
        if (q.isEmpty() || candidates.isEmpty()) return null
        val keyed = candidates.map { it to normalizeAppKey(it) }.filter { it.second.isNotEmpty() }
        keyed.firstOrNull { it.second == q }?.let { return it.first }
        keyed.firstOrNull { it.second.startsWith(q) || q.startsWith(it.second) }?.let { return it.first }
        keyed.firstOrNull { it.second.contains(q) || q.contains(it.second) }?.let { return it.first }
        val maxDistance = when {
            q.length <= 4 -> 1
            q.length <= 8 -> 2
            else -> 3
        }
        var best: String? = null
        var bestDistance = Int.MAX_VALUE
        for ((label, key) in keyed) {
            val distance = levenshtein(q, key)
            if (distance < bestDistance) {
                bestDistance = distance
                best = label
            }
        }
        return if (bestDistance <= maxDistance) best else null
    }

    fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var previous = IntArray(b.length + 1) { it }
        var current = IntArray(b.length + 1)
        for (i in 1..a.length) {
            current[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = minOf(previous[j] + 1, current[j - 1] + 1, previous[j - 1] + cost)
            }
            val swap = previous
            previous = current
            current = swap
        }
        return previous[b.length]
    }

    fun clampPercent(percent: Int): Int = percent.coerceIn(0, 100)

    /** Extracts a percent from "50", "50%" or "set 50"; null when there is no number. */
    fun parsePercent(value: String?): Int? {
        val number = value?.let { Regex("""\d{1,3}""").find(it)?.value?.toIntOrNull() } ?: return null
        return clampPercent(number)
    }

    /** Stream volume index for a percent of [maxIndex]; always within 0..maxIndex. */
    fun volumeIndexForPercent(percent: Int, maxIndex: Int): Int {
        if (maxIndex <= 0) return 0
        return (clampPercent(percent) / 100.0 * maxIndex).roundToInt().coerceIn(0, maxIndex)
    }

    fun percentForVolumeIndex(index: Int, maxIndex: Int): Int {
        if (maxIndex <= 0) return 0
        return clampPercent((index.coerceIn(0, maxIndex) * 100.0 / maxIndex).roundToInt())
    }

    /** Settings.System brightness (0-255). Never fully black: floor keeps the screen usable. */
    fun brightnessValueForPercent(percent: Int): Int =
        (clampPercent(percent) / 100.0 * 255).roundToInt().coerceIn(10, 255)

    /** Normalises a settings-panel name, or null when it is not on the allowlist. */
    fun normalizePanel(panel: String): String? {
        val key = panel.lowercase().trim().replace(Regex("[\\s_-]+"), " ")
        val canonical = when (key) {
            "wifi", "wi fi" -> "wifi"
            "bluetooth", "bt" -> "bluetooth"
            "data", "mobile data", "internet", "network" -> "data"
            "dnd", "do not disturb", "zen" -> "dnd"
            "volume" -> "volume"
            "brightness", "display" -> "brightness"
            "battery" -> "battery"
            "sound", "audio" -> "sound"
            "apps", "applications" -> "apps"
            "location", "gps" -> "location"
            "accessibility" -> "accessibility"
            "main", "settings", "" -> "main"
            else -> return null
        }
        return canonical.takeIf { it in SETTINGS_PANELS }
    }

    fun isAllowedSettingsPanel(panel: String): Boolean = normalizePanel(panel) != null

    /** Normalises a deviceControl setting name, or null when unsupported. */
    fun normalizeSetting(setting: String): String? =
        when (setting.lowercase().trim().replace(Regex("[\\s_-]+"), " ")) {
            "flashlight", "torch" -> "flashlight"
            "volume", "sound", "audio" -> "volume"
            "brightness", "screen brightness" -> "brightness"
            "wifi", "wi fi" -> "wifi"
            "bluetooth", "bt" -> "bluetooth"
            "data", "mobile data", "internet" -> "data"
            "dnd", "do not disturb" -> "dnd"
            "media", "music", "playback" -> "media"
            "battery" -> "battery"
            "settings", "main" -> "settings"
            else -> null
        }

    /** Normalises a media service: youtube, ytmusic or spotify; null when unknown. */
    fun normalizeMediaService(service: String?): String? {
        if (service.isNullOrBlank()) return "youtube"
        return when (normalizeAppKey(service)) {
            "youtube", "yt" -> "youtube"
            "ytmusic", "youtubemusic", "music" -> "ytmusic"
            "spotify" -> "spotify"
            else -> null
        }
    }

    fun mediaServicePackage(service: String): String? = when (service) {
        "youtube" -> "com.google.android.youtube"
        "ytmusic" -> "com.google.android.apps.youtube.music"
        "spotify" -> "com.spotify.music"
        else -> null
    }

    fun mediaServiceLabel(service: String): String = when (service) {
        "youtube" -> "YouTube"
        "ytmusic" -> "YouTube Music"
        "spotify" -> "Spotify"
        else -> service
    }

    /** Normalises a messaging app: sms or whatsapp; null when unknown. */
    fun normalizeMessageApp(app: String?): String? {
        if (app.isNullOrBlank()) return "sms"
        return when (normalizeAppKey(app)) {
            "sms", "message", "messages", "text" -> "sms"
            "whatsapp", "wa" -> "whatsapp"
            else -> null
        }
    }

    /** True when [value] looks like a phone number rather than a contact name. */
    fun isPhoneLike(value: String): Boolean {
        val trimmed = value.trim()
        if (trimmed.isEmpty() || trimmed.length > 24) return false
        if (!trimmed.all { it.isDigit() || it in "+ ()-" }) return false
        val digits = trimmed.count { it.isDigit() }
        return digits in 3..20
    }

    /** Digits with an optional leading +, or null when not a usable number. */
    fun sanitizePhone(value: String): String? {
        if (!isPhoneLike(value)) return null
        val trimmed = value.trim()
        if (trimmed.count { it == '+' } > 1) return null
        if ('+' in trimmed && !trimmed.startsWith('+')) return null
        val normalized = (if (trimmed.startsWith('+')) "+" else "") + trimmed.filter { it.isDigit() }
        return normalized.takeIf { it.count { c -> c.isDigit() } in 3..20 }
    }

    /** wa.me needs bare international digits (no +, no leading 00); null when unusable. */
    fun whatsappNumber(value: String): String? {
        val sanitized = sanitizePhone(value) ?: return null
        var digits = sanitized.filter { it.isDigit() }
        if (digits.startsWith("00")) digits = digits.drop(2)
        return digits.takeIf { it.length in 7..15 }
    }

    fun isValidAlarmTime(hour: Int, minute: Int): Boolean = hour in 0..23 && minute in 0..59

    fun clampTimerSeconds(seconds: Int): Int = seconds.coerceIn(1, MAX_TIMER_SECONDS)

    fun formatBytes(bytes: Long): String {
        if (bytes < 0) return "unknown"
        val units = listOf("B", "KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var unit = 0
        while (value >= 1024 && unit < units.lastIndex) {
            value /= 1024
            unit++
        }
        return if (unit == 0) "$bytes B" else "%.1f %s".format(value, units[unit])
    }
}

/**
 * Real Android implementation of [DeviceActions].
 *
 * Honesty rules: a [ActionResult.Success] only claims what Android accepted
 * (an intent was started, a setting was written and read back, a media key
 * was dispatched). Panels that Android does not let apps toggle directly
 * (Wi-Fi, Bluetooth, mobile data, DND) open the system panel and say so.
 * Direct calling ([Intent.ACTION_CALL]) happens only when the caller passed
 * `directAllowed = true` AND the CALL_PHONE permission is granted; otherwise
 * the dialer opens prefilled and the user taps call. Contact-name lookup
 * needs READ_CONTACTS and reports [ActionResult.NeedsPermission] without it.
 */
internal class DeviceActionExecutor(context: Context) : DeviceActions {
    private val context: Context = context.applicationContext

    init {
        registerTorchCallbackOnce()
    }

    // ------------------------------------------------------------------ apps

    override fun openApp(name: String): ActionResult {
        val query = name.trim()
        if (query.isEmpty()) return ActionResult.Error("Which app should I open?")
        DeviceActionValidation.aliasPackage(query)?.let { pkg ->
            launchPackage(pkg)?.let { return it }
        }
        // Fuzzy match against installed launcher labels.
        val launchables = launcherApps()
        val match = DeviceActionValidation.fuzzyMatch(query, launchables.keys.toList())
        if (match != null) {
            launchables[match]?.let { pkg -> launchPackage(pkg)?.let { return it } }
        }
        return ActionResult.Error(
            "I couldn't find an installed app matching \"$query\". It may not be installed."
        )
    }

    private fun launcherApps(): Map<String, String> = runCatching {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val result = LinkedHashMap<String, String>()
        for (info in context.packageManager.queryIntentActivities(intent, 0)) {
            val label = info.loadLabel(context.packageManager)?.toString()?.trim().orEmpty()
            val pkg = info.activityInfo?.packageName.orEmpty()
            if (label.isNotEmpty() && pkg.isNotEmpty()) result.putIfAbsent(label, pkg)
        }
        result
    }.getOrDefault(emptyMap())

    /** Success when launched, null when the package has no launch intent. */
    private fun launchPackage(packageName: String): ActionResult? {
        val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return null
        val label = runCatching {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
        }.getOrDefault(packageName)
        return when (val result = start(intent)) {
            is ActionResult.Success -> ActionResult.Success("Opened $label.")
            else -> result
        }
    }

    // ----------------------------------------------------------------- media

    override fun playMedia(query: String, service: String?): ActionResult {
        val clean = query.trim()
        if (clean.isEmpty()) return ActionResult.Error("What should I play?")
        val canonical = DeviceActionValidation.normalizeMediaService(service)
            ?: return ActionResult.Error("I can play on YouTube, YouTube Music or Spotify.")
        val label = DeviceActionValidation.mediaServiceLabel(canonical)
        val pkg = DeviceActionValidation.mediaServicePackage(canonical)
        if (pkg != null) {
            val intent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
                putExtra(SearchManager.QUERY, clean)
                setPackage(pkg)
            }
            if (start(intent) is ActionResult.Success) {
                return ActionResult.Success("Asked $label to play \"$clean\".")
            }
        }
        // Web fallback: opens search results in the browser/app; not playback.
        val encoded = Uri.encode(clean)
        val url = when (canonical) {
            "ytmusic" -> "https://music.youtube.com/search?q=$encoded"
            "spotify" -> "https://open.spotify.com/search/$encoded"
            else -> "https://www.youtube.com/results?search_query=$encoded"
        }
        return when (val result = start(Intent(Intent.ACTION_VIEW, Uri.parse(url)))) {
            is ActionResult.Success ->
                ActionResult.Success("Opened $label search results for \"$clean\"; tap a result to play it.")
            else -> ActionResult.Error("I couldn't open $label for \"$clean\".")
        }
    }

    override fun mediaKey(action: String): ActionResult {
        val keyCode = when (action.lowercase().trim().replace(Regex("[\\s_-]+"), "")) {
            "play", "resume" -> KeyEvent.KEYCODE_MEDIA_PLAY
            "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
            "toggle", "playpause" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            "next", "skip" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "prev", "previous", "back" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            else -> return ActionResult.Error("Media action must be play, pause, toggle, next or previous.")
        }
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return ActionResult.Error("Audio service is unavailable.")
        val now = SystemClock.uptimeMillis()
        return runCatching {
            audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
            audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
            val verb = when (keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY -> "Play"
                KeyEvent.KEYCODE_MEDIA_PAUSE -> "Pause"
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> "Play/pause"
                KeyEvent.KEYCODE_MEDIA_NEXT -> "Next track"
                else -> "Previous track"
            }
            ActionResult.Success("$verb key sent to the media player.")
        }.getOrElse { ActionResult.Error("I couldn't send that media key.") }
    }

    // ------------------------------------------------------------ call / msg

    override fun makeCall(nameOrNumber: String, directAllowed: Boolean): ActionResult {
        val (number, display) = when (val resolved = resolveNumber(nameOrNumber)) {
            is NumberResolution.Found -> resolved.number to resolved.displayName
            is NumberResolution.Failed -> return resolved.result
        }
        val canCallDirectly = directAllowed && hasPermission(Manifest.permission.CALL_PHONE)
        val action = if (canCallDirectly) Intent.ACTION_CALL else Intent.ACTION_DIAL
        val result = start(Intent(action, Uri.parse("tel:$number")))
        if (result !is ActionResult.Success) {
            return ActionResult.Error("No phone app could handle that call.")
        }
        return if (canCallDirectly) {
            ActionResult.Success("Calling $display.")
        } else {
            val note = if (directAllowed) {
                " Direct calling needs the phone permission, so I opened the dialer instead."
            } else {
                ""
            }
            ActionResult.Success("Opened the dialer for $display; tap call to place it.$note")
        }
    }

    override fun sendMessage(contact: String, message: String, app: String?): ActionResult {
        val text = message.trim()
        if (text.isEmpty()) return ActionResult.Error("What should the message say?")
        if (text.length > 1000) return ActionResult.Error("That message is too long.")
        val canonical = DeviceActionValidation.normalizeMessageApp(app)
            ?: return ActionResult.Error("I can open a message in SMS or WhatsApp.")
        val (number, display) = when (val resolved = resolveNumber(contact)) {
            is NumberResolution.Found -> resolved.number to resolved.displayName
            is NumberResolution.Failed -> return resolved.result
        }
        return if (canonical == "whatsapp") {
            val digits = DeviceActionValidation.whatsappNumber(number)
                ?: return ActionResult.Error("WhatsApp needs a full international number for $display.")
            val uri = Uri.parse("https://wa.me/$digits?text=${Uri.encode(text)}")
            val inApp = start(Intent(Intent.ACTION_VIEW, uri).setPackage("com.whatsapp"))
            val result = if (inApp is ActionResult.Success) inApp
            else start(Intent(Intent.ACTION_VIEW, uri))
            if (result is ActionResult.Success) {
                ActionResult.Success("Opened WhatsApp chat with $display with your message ready; tap send to deliver it.")
            } else {
                ActionResult.Error("I couldn't open WhatsApp for $display.")
            }
        } else {
            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$number")).apply {
                putExtra("sms_body", text)
            }
            if (start(intent) is ActionResult.Success) {
                ActionResult.Success("Opened a text message to $display with your message ready; tap send to deliver it.")
            } else {
                ActionResult.Error("No messaging app could open that text.")
            }
        }
    }

    private sealed interface NumberResolution {
        data class Found(val number: String, val displayName: String) : NumberResolution
        data class Failed(val result: ActionResult) : NumberResolution
    }

    /** Phone number as-is, or a contacts lookup by (fuzzy) name. */
    private fun resolveNumber(nameOrNumber: String): NumberResolution {
        val query = nameOrNumber.trim()
        if (query.isEmpty()) return NumberResolution.Failed(ActionResult.Error("Who should I contact?"))
        DeviceActionValidation.sanitizePhone(query)?.let {
            return NumberResolution.Found(it, it)
        }
        if (!hasPermission(Manifest.permission.READ_CONTACTS)) {
            return NumberResolution.Failed(
                ActionResult.NeedsPermission(
                    Manifest.permission.READ_CONTACTS,
                    "Contacts permission is needed to look up \"$query\". " +
                        "Give me the number instead, or allow contacts access.",
                )
            )
        }
        val like = "%" + query.replace("%", "").replace("_", "") + "%"
        val matches = mutableListOf<Pair<String, String>>()
        runCatching {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER,
                ),
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
                arrayOf(like),
                null,
            )?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numberIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext() && matches.size < 50) {
                    val name = if (nameIndex >= 0) cursor.getString(nameIndex)?.trim().orEmpty() else ""
                    val number = if (numberIndex >= 0) cursor.getString(numberIndex)?.trim().orEmpty() else ""
                    val sanitized = DeviceActionValidation.sanitizePhone(number)
                    if (name.isNotEmpty() && sanitized != null) matches += name to sanitized
                }
            }
        }
        if (matches.isEmpty()) {
            return NumberResolution.Failed(
                ActionResult.Error("I couldn't find a contact matching \"$query\".")
            )
        }
        val distinctNames = matches.map { it.first }.distinct()
        val chosenName = distinctNames.firstOrNull { it.equals(query, ignoreCase = true) }
            ?: DeviceActionValidation.fuzzyMatch(query, distinctNames)
            ?: if (distinctNames.size == 1) distinctNames.single() else null
            ?: return NumberResolution.Failed(
                ActionResult.Error(
                    "More than one contact matches \"$query\" (${distinctNames.take(4).joinToString(", ")}). Which one?"
                )
            )
        val number = matches.first { it.first == chosenName }.second
        return NumberResolution.Found(number, chosenName)
    }

    // --------------------------------------------------------- device control

    override fun deviceControl(setting: String, value: String?): ActionResult {
        val canonical = DeviceActionValidation.normalizeSetting(setting)
            ?: return ActionResult.Error(
                "I can control flashlight, volume, brightness, Wi-Fi, Bluetooth, mobile data, Do Not Disturb, media and battery."
            )
        val rawValue = value?.trim()?.lowercase().orEmpty()
        return when (canonical) {
            "flashlight" -> setFlashlight(rawValue)
            "volume" -> setVolume(rawValue)
            "brightness" -> setBrightness(rawValue)
            "media" -> mediaKey(rawValue.ifEmpty { "toggle" })
            "settings" -> openSettings(rawValue.ifEmpty { "main" })
            "battery" -> ActionResult.Success(batteryMessage())
            // Android does not let apps toggle these directly on modern
            // versions; open the system panel and say so honestly.
            "wifi", "bluetooth", "data", "dnd" -> when (val result = openSettings(canonical)) {
                is ActionResult.Success -> ActionResult.Success(
                    "Opened the ${panelLabel(canonical)} panel; Android needs you to switch it there."
                )
                else -> result
            }
            else -> ActionResult.Error("Unsupported setting: $setting")
        }
    }

    private fun setFlashlight(value: String): ActionResult {
        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: return ActionResult.Error("Camera service is unavailable.")
        val cameraId = runCatching {
            cameraManager.cameraIdList.firstOrNull { id ->
                cameraManager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        }.getOrNull() ?: return ActionResult.Error("This phone has no flashlight I can control.")
        val target = when (value) {
            "on", "enable", "start", "" -> true
            "off", "disable", "stop" -> false
            "toggle" -> !torchOn
            else -> return ActionResult.Error("Flashlight value must be on, off or toggle.")
        }
        return try {
            cameraManager.setTorchMode(cameraId, target)
            // The registered TorchCallback confirms/corrects this state.
            torchOn = target
            ActionResult.Success(if (target) "Flashlight on." else "Flashlight off.")
        } catch (_: CameraAccessException) {
            ActionResult.Error("The flashlight is busy (the camera may be in use).")
        } catch (_: Exception) {
            ActionResult.Error("I couldn't change the flashlight.")
        }
    }

    private fun setVolume(value: String): ActionResult {
        if (value == "open" || value == "panel") return openSettings("volume")
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return ActionResult.Error("Audio service is unavailable.")
        val stream = AudioManager.STREAM_MUSIC
        val max = audio.getStreamMaxVolume(stream)
        return runCatching {
            when (value) {
                "up", "increase", "louder", "raise" ->
                    audio.adjustStreamVolume(stream, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                "down", "decrease", "quieter", "lower" ->
                    audio.adjustStreamVolume(stream, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                "mute", "silent", "off" ->
                    audio.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
                "unmute", "on" ->
                    audio.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI)
                else -> {
                    val percent = DeviceActionValidation.parsePercent(value)
                        ?: return ActionResult.Error("Volume value must be up, down, mute, unmute or a percent.")
                    audio.setStreamVolume(
                        stream,
                        DeviceActionValidation.volumeIndexForPercent(percent, max),
                        AudioManager.FLAG_SHOW_UI,
                    )
                }
            }
            val nowPercent = DeviceActionValidation.percentForVolumeIndex(
                audio.getStreamVolume(stream), max,
            )
            ActionResult.Success("Media volume is now $nowPercent%.")
        }.getOrElse { ActionResult.Error("I couldn't change the volume.") }
    }

    private fun setBrightness(value: String): ActionResult {
        if (value == "open" || value == "panel") return openSettings("brightness")
        if (!Settings.System.canWrite(context)) {
            // Special grant, not a runtime permission: open the system screen
            // where the user allows "modify system settings" for this app.
            start(
                Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
                    data = Uri.parse("package:${context.packageName}")
                }
            )
            return ActionResult.NeedsPermission(
                Manifest.permission.WRITE_SETTINGS,
                "Brightness needs the special \"modify system settings\" permission. " +
                    "I opened that settings screen; allow it there, then ask me again.",
            )
        }
        val percent = when (value) {
            "up", "increase", "brighter" -> currentBrightnessPercent() + 20
            "down", "decrease", "dimmer" -> currentBrightnessPercent() - 20
            else -> DeviceActionValidation.parsePercent(value)
                ?: return ActionResult.Error("Brightness value must be a percent, up or down.")
        }
        val clamped = DeviceActionValidation.clampPercent(percent)
        val written = runCatching {
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
            )
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS,
                DeviceActionValidation.brightnessValueForPercent(clamped),
            )
        }.getOrDefault(false)
        if (!written) return ActionResult.Error("Android refused the brightness change.")
        val readBack = currentBrightnessPercent()
        return ActionResult.Success("Brightness set to about $readBack%.")
    }

    private fun currentBrightnessPercent(): Int = runCatching {
        val raw = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
        DeviceActionValidation.clampPercent((raw * 100.0 / 255).roundToInt())
    }.getOrDefault(50)

    // ------------------------------------------------------------ alarm/timer

    override fun setAlarmOrTimer(
        hour: Int?,
        minute: Int?,
        durationSeconds: Int?,
        label: String?,
    ): ActionResult {
        val cleanLabel = label?.trim()?.take(100)?.takeIf { it.isNotEmpty() }
        if (durationSeconds != null) {
            if (durationSeconds <= 0) return ActionResult.Error("Timer duration must be positive.")
            val seconds = DeviceActionValidation.clampTimerSeconds(durationSeconds)
            val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
                putExtra(AlarmClock.EXTRA_LENGTH, seconds)
                putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                if (cleanLabel != null) putExtra(AlarmClock.EXTRA_MESSAGE, cleanLabel)
            }
            return if (start(intent) is ActionResult.Success) {
                ActionResult.Success("Timer set for ${describeDuration(seconds)}${cleanLabel?.let { " ($it)" } ?: ""}.")
            } else {
                ActionResult.Error("No clock app is available to set a timer.")
            }
        }
        val h = hour ?: return ActionResult.Error("Alarm needs an hour and minute, or a timer duration.")
        val m = minute ?: 0
        if (!DeviceActionValidation.isValidAlarmTime(h, m)) {
            return ActionResult.Error("Alarm time must be hour 0-23 and minute 0-59.")
        }
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, h)
            putExtra(AlarmClock.EXTRA_MINUTES, m)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            if (cleanLabel != null) putExtra(AlarmClock.EXTRA_MESSAGE, cleanLabel)
        }
        return if (start(intent) is ActionResult.Success) {
            ActionResult.Success(
                "Alarm set for %02d:%02d%s.".format(h, m, cleanLabel?.let { " ($it)" } ?: "")
            )
        } else {
            ActionResult.Error("No clock app is available to set an alarm.")
        }
    }

    private fun describeDuration(seconds: Int): String {
        val hours = seconds / 3600
        val minutes = (seconds % 3600) / 60
        val rest = seconds % 60
        val parts = mutableListOf<String>()
        if (hours > 0) parts += "$hours hour${if (hours == 1) "" else "s"}"
        if (minutes > 0) parts += "$minutes minute${if (minutes == 1) "" else "s"}"
        if (rest > 0 || parts.isEmpty()) parts += "$rest second${if (rest == 1) "" else "s"}"
        return parts.joinToString(" ")
    }

    // --------------------------------------------------------------- settings

    override fun openSettings(panel: String): ActionResult {
        val canonical = DeviceActionValidation.normalizePanel(panel)
            ?: return ActionResult.Error(
                "I can open these settings: ${DeviceActionValidation.SETTINGS_PANELS.joinToString(", ")}."
            )
        val action = settingsAction(canonical)
        val result = start(Intent(action))
        if (result is ActionResult.Success) {
            return ActionResult.Success("Opened ${panelLabel(canonical)} settings.")
        }
        // Panel intents are not handled on every OEM build; fall back to the
        // classic settings screens before giving up.
        val fallback = when (canonical) {
            "wifi" -> Settings.ACTION_WIFI_SETTINGS
            "data" -> Settings.ACTION_WIRELESS_SETTINGS
            "volume" -> Settings.ACTION_SOUND_SETTINGS
            else -> null
        }
        if (fallback != null && fallback != action &&
            start(Intent(fallback)) is ActionResult.Success
        ) {
            return ActionResult.Success("Opened ${panelLabel(canonical)} settings.")
        }
        return ActionResult.Error("I couldn't open ${panelLabel(canonical)} settings on this phone.")
    }

    private fun settingsAction(panel: String): String = when (panel) {
        "wifi" -> if (Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_WIFI
            else Settings.ACTION_WIFI_SETTINGS
        "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
        "data" -> if (Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_INTERNET_CONNECTIVITY
            else Settings.ACTION_WIRELESS_SETTINGS
        "dnd" -> Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS
        "volume" -> if (Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_VOLUME
            else Settings.ACTION_SOUND_SETTINGS
        "brightness" -> Settings.ACTION_DISPLAY_SETTINGS
        "battery" -> Settings.ACTION_BATTERY_SAVER_SETTINGS
        "sound" -> Settings.ACTION_SOUND_SETTINGS
        "apps" -> Settings.ACTION_APPLICATION_SETTINGS
        "location" -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
        "accessibility" -> Settings.ACTION_ACCESSIBILITY_SETTINGS
        else -> Settings.ACTION_SETTINGS
    }

    private fun panelLabel(panel: String): String = when (panel) {
        "wifi" -> "Wi-Fi"
        "bluetooth" -> "Bluetooth"
        "data" -> "mobile data"
        "dnd" -> "Do Not Disturb"
        "volume" -> "volume"
        "brightness" -> "display"
        "battery" -> "battery"
        "sound" -> "sound"
        "apps" -> "apps"
        "location" -> "location"
        "accessibility" -> "accessibility"
        else -> "system"
    }

    // ------------------------------------------------------------ misc intents

    override fun copyText(text: String): ActionResult {
        val clean = text.trim()
        if (clean.isEmpty()) return ActionResult.Error("Nothing to copy.")
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return ActionResult.Error("Clipboard is unavailable.")
        return runCatching {
            clipboard.setPrimaryClip(ClipData.newPlainText("Shyly", clean))
            ActionResult.Success("Copied to the clipboard.")
        }.getOrElse { ActionResult.Error("I couldn't copy that text.") }
    }

    override fun shareText(text: String): ActionResult {
        val clean = text.trim()
        if (clean.isEmpty()) return ActionResult.Error("Nothing to share.")
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, clean)
        }
        val chooser = Intent.createChooser(send, "Share via")
        return if (start(chooser) is ActionResult.Success) {
            ActionResult.Success("Opened the share sheet; pick an app to send it.")
        } else {
            ActionResult.Error("No app is available to share that text.")
        }
    }

    override fun openCamera(): ActionResult =
        if (start(Intent(MediaStore.ACTION_IMAGE_CAPTURE)) is ActionResult.Success) {
            ActionResult.Success("Opened the camera.")
        } else {
            ActionResult.Error("No camera app is available.")
        }

    override fun mapsNavigate(query: String): ActionResult {
        val clean = query.trim()
        if (clean.isEmpty()) return ActionResult.Error("Where should I navigate to?")
        val geo = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=${Uri.encode(clean)}"))
        if (start(geo) is ActionResult.Success) {
            return ActionResult.Success("Opened maps for \"$clean\".")
        }
        val web = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://www.google.com/maps/search/?api=1&query=${Uri.encode(clean)}"),
        )
        return if (start(web) is ActionResult.Success) {
            ActionResult.Success("Opened maps search for \"$clean\".")
        } else {
            ActionResult.Error("I couldn't open maps for \"$clean\".")
        }
    }

    override fun openWebsite(url: String): ActionResult {
        var raw = url.trim()
        if (raw.isEmpty()) return ActionResult.Error("Which website should I open?")
        if (!raw.contains("://") && !raw.contains(' ') && raw.contains('.')) {
            raw = "https://$raw"
        }
        val valid = OpenWebsiteTool.normalizeAndValidateUrl(raw)
            ?: return ActionResult.Error("That doesn't look like a valid website address.")
        return if (start(Intent(Intent.ACTION_VIEW, Uri.parse(valid))) is ActionResult.Success) {
            ActionResult.Success("Opened $valid.")
        } else {
            ActionResult.Error("No browser could open $valid.")
        }
    }

    // ------------------------------------------------------------------- info

    override fun batteryInfo(): BatteryInfo {
        val intent = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        if (intent == null) return BatteryInfo(null, false, "unknown", null)
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val percent = if (level >= 0 && scale > 0) {
            DeviceActionValidation.clampPercent((level * 100.0 / scale).roundToInt())
        } else {
            null
        }
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val health = when (intent.getIntExtra(BatteryManager.EXTRA_HEALTH, -1)) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "good"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "overheating"
            BatteryManager.BATTERY_HEALTH_DEAD -> "dead"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "over voltage"
            BatteryManager.BATTERY_HEALTH_COLD -> "cold"
            BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "failing"
            else -> "unknown"
        }
        val temperatureTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        val temperatureC = if (temperatureTenths == Int.MIN_VALUE) null else temperatureTenths / 10.0
        return BatteryInfo(percent, charging, health, temperatureC)
    }

    private fun batteryMessage(): String {
        val info = batteryInfo()
        val percentPart = info.percent?.let { "Battery is at $it%" } ?: "Battery level is unknown"
        val chargingPart = if (info.charging) " and charging" else ""
        return "$percentPart$chargingPart (health: ${info.health})."
    }

    override fun storageInfo(): StorageInfo {
        val stat = StatFs(Environment.getDataDirectory().absolutePath)
        val total = stat.totalBytes
        val free = stat.availableBytes
        return StorageInfo(totalBytes = total, freeBytes = free, usedBytes = (total - free).coerceAtLeast(0))
    }

    override fun ramInfo(): RamInfo {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val info = ActivityManager.MemoryInfo()
        activityManager?.getMemoryInfo(info)
        return RamInfo(
            totalBytes = info.totalMem,
            availableBytes = info.availMem,
            lowMemory = info.lowMemory,
        )
    }

    // ---------------------------------------------------------------- helpers

    private fun hasPermission(permission: String): Boolean =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    /** Starts an activity from the application context; never throws. */
    private fun start(intent: Intent): ActionResult {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            ActionResult.Success("Started.")
        } catch (_: ActivityNotFoundException) {
            ActionResult.Error("No app can handle that.")
        } catch (_: SecurityException) {
            ActionResult.Error("Android refused that action (permission denied).")
        } catch (_: Exception) {
            ActionResult.Error("That action couldn't be started.")
        }
    }

    private fun registerTorchCallbackOnce() {
        synchronized(torchLock) {
            if (torchCallbackRegistered) return
            val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
                ?: return
            runCatching {
                cameraManager.registerTorchCallback(
                    object : CameraManager.TorchCallback() {
                        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                            torchOn = enabled
                        }

                        override fun onTorchModeUnavailable(cameraId: String) {
                            torchOn = false
                        }
                    },
                    Handler(Looper.getMainLooper()),
                )
                torchCallbackRegistered = true
            }
        }
    }

    private companion object {
        val torchLock = Any()

        /** Last verified torch state (TorchCallback), used for toggle. */
        @Volatile
        var torchOn: Boolean = false

        @Volatile
        var torchCallbackRegistered: Boolean = false
    }
}
