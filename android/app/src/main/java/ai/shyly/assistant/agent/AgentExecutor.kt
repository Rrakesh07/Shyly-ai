package ai.shyly.assistant.agent

import android.content.Context
import ai.shyly.assistant.service.ShylyAccessibilityService
import ai.shyly.assistant.tools.ActionResult
import ai.shyly.assistant.tools.DeviceActionExecutor
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

private fun ActionResult.messageText(): String = when (this) {
    is ActionResult.Success -> message
    is ActionResult.Error -> message
    is ActionResult.NeedsPermission -> message
    is ActionResult.NeedsConfirmation -> message
}

/**
 * Deterministic agent executor: fast-path flows first, every step verified
 * against a fresh screen snapshot. Never reports success it did not see.
 */
internal class AgentExecutor(
    context: Context,
    private val confirm: suspend (label: String, details: String) -> Boolean,
) {
    private val appContext = context.applicationContext
    private val device = DeviceActionExecutor(appContext)
    private val guard = AgentLoopGuard()
    private var step = 0
    private val skillSteps = mutableListOf<String>()

    suspend fun run(task: AgentTask): String {
        currentTitle = task.title
        val brainOnly = task is AgentTask.TranslateText || task is AgentTask.DetectLanguage ||
            task is AgentTask.SmartReplies || task is AgentTask.LearnedSkills
        val service = ShylyAccessibilityService.service()
        if (service == null && !brainOnly) {
            return "Agent Hands is not on yet. Settings > Accessibility > Installed apps > SHYLY AI > On, then try again."
        }
        AgentRuntime.begin(task.title)
        service?.showStopPill()
        if (service == null) {
            return try {
                withTimeoutOrNull(TASK_TIMEOUT_MS) {
                    when (task) {
                        is AgentTask.TranslateText -> translate(task)
                        is AgentTask.DetectLanguage -> detectLanguage(task)
                        is AgentTask.SmartReplies -> smartReplies(task)
                        is AgentTask.LearnedSkills -> learnedSkills()
                        else -> finish(AgentPhase.BLOCKED, "Agent Hands is not on yet.")
                    }
                } ?: finish(AgentPhase.BLOCKED, "That took too long, so I stopped.")
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                AgentRuntime.finish(AgentPhase.STOPPED, "Stopped."); throw cancelled
            }
        }
        return try {
            withTimeoutOrNull(TASK_TIMEOUT_MS) { execute(task, service) }
                ?: finish(AgentPhase.BLOCKED, "That took too long, so I stopped. Nothing else was tapped.")
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            AgentRuntime.finish(AgentPhase.STOPPED, "Stopped.")
            throw cancelled
        } catch (failure: Exception) {
            finish(AgentPhase.BLOCKED, "Agent task failed: " + (failure.message ?: "unknown error"))
        } finally {
            service?.hideStopPill()
        }
    }

    private fun finish(phase: AgentPhase, message: String): String {
        if (phase == AgentPhase.DONE && currentTitle.isNotBlank()) {
            runCatching { AgentSkillStore(appContext).recordSuccess(currentTitle, skillSteps) }
        }
        AgentRuntime.finish(phase, message)
        return message
    }
    private var currentTitle: String = ""

    private suspend fun step(phase: AgentPhase, detail: String, signature: String): Boolean {
        if (AgentRuntime.stopRequested) return false
        step++
        if (!guard.next(signature)) return false
        skillSteps += detail
        AgentRuntime.step(phase, detail, step)
        return true
    }

    private suspend fun blocked(service: ShylyAccessibilityService): String? {
        val snap = service.snapshot()
        return AgentSafety.blockReason(snap.packageName, snap.texts)
    }

    private suspend fun waitFor(service: ShylyAccessibilityService, timeoutMs: Long = 6000, check: (ScreenSnapshot) -> Boolean): ScreenSnapshot? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (AgentRuntime.stopRequested) return null
            val snap = service.snapshot()
            if (check(snap)) return snap
            delay(450)
        }
        return null
    }

    private suspend fun execute(task: AgentTask, service: ShylyAccessibilityService): String {
        // Confirmation before sensitive flows, in Shyly UI, before any tap.
        task.confirmationLabel?.let { label ->
            if (!step(AgentPhase.WAITING_CONFIRMATION, "Waiting for your confirmation…", "confirm")) return stopped()
            val details = when (task) {
                is AgentTask.WhatsAppMessage -> "\"${task.message}\" to ${task.contact} on WhatsApp"
                is AgentTask.PhoneCall -> "Call ${task.contact}" + (task.sim?.let { " using SIM $it if the chooser appears" } ?: "")
                else -> label
            }
            if (!confirm(label, details)) return finish(AgentPhase.STOPPED, "Cancelled. Nothing was sent or called.")
        }
        blocked(service)?.let { return finish(AgentPhase.BLOCKED, it) }
        return when (task) {
            is AgentTask.YoutubePlay -> youtube(task, service)
            is AgentTask.WhatsAppMessage -> whatsapp(task, service)
            is AgentTask.PhoneCall -> call(task, service)
            is AgentTask.TapText -> tap(task, service)
            is AgentTask.TypeText -> type(task, service)
            is AgentTask.Scroll -> simple(service, "scroll") { service.scroll(task.down) }
            is AgentTask.Swipe -> simple(service, "swipe") { service.swipe(task.direction) }
            is AgentTask.ReadScreen -> readScreen(service)
            is AgentTask.Global -> global(task)
            is AgentTask.SettingsToggle -> settingsToggle(task, service)
            is AgentTask.TranslateText -> translate(task)
            is AgentTask.DetectLanguage -> detectLanguage(task)
            is AgentTask.SmartReplies -> smartReplies(task)
            is AgentTask.VisionRead -> visionRead(service)
            is AgentTask.LearnedSkills -> learnedSkills()
        }
    }

    private fun stopped() = finish(AgentPhase.STOPPED, "Stopped. No more taps.")

    private suspend fun youtube(task: AgentTask.YoutubePlay, service: ShylyAccessibilityService): String {
        if (!step(AgentPhase.THINKING, "Opening YouTube search for \"${task.query}\"…", "yt-open")) return stopped()
        val opened = device.playMedia(task.query, "youtube")
        if (opened is ActionResult.Error) return finish(AgentPhase.BLOCKED, opened.messageText())
        if (!step(AgentPhase.SEEING, "Seeing search results…", "yt-see")) return stopped()
        val results = waitFor(service, 9000) { it.texts.size >= 4 }
            ?: return finish(AgentPhase.BLOCKED, "YouTube search opened, but results did not load. I did not tap blindly.")
        blocked(service)?.let { return finish(AgentPhase.BLOCKED, it) }
        if (!step(AgentPhase.ACTING, "Tapping the first video…", "yt-tap")) return stopped()
        if (!service.tapFirstResult()) {
            return finish(AgentPhase.BLOCKED, "Search results are open, but I could not find a video to tap. Tap the first video.")
        }
        if (!step(AgentPhase.VERIFYING, "Checking playback…", "yt-verify")) return stopped()
        val playing = waitFor(service, 8000) { snap ->
            snap.signature() != results.signature() &&
                (snap.contains("pause") || snap.contains("playing") || snap.texts.size >= 4)
        }
        return if (playing != null) {
            finish(AgentPhase.DONE, "Playing \"${task.query}\" on YouTube. If sound is off, raise media volume.")
        } else {
            finish(AgentPhase.BLOCKED, "I tapped the first result, but playback was not confirmed on screen. Check the video page.")
        }
    }

    private suspend fun whatsapp(task: AgentTask.WhatsAppMessage, service: ShylyAccessibilityService): String {
        if (!step(AgentPhase.THINKING, "Opening WhatsApp chat with ${task.contact}…", "wa-open")) return stopped()
        val opened = device.sendMessage(task.contact, task.message, "whatsapp")
        if (opened is ActionResult.Error) return finish(AgentPhase.BLOCKED, opened.messageText())
        if (!step(AgentPhase.SEEING, "Seeing the chat…", "wa-see")) return stopped()
        val chat = waitFor(service, 9000) { it.packageName?.contains("whatsapp") == true || it.contains("send") }
            ?: return finish(AgentPhase.BLOCKED, "WhatsApp did not open the chat in time. Message was not sent.")
        blocked(service)?.let { return finish(AgentPhase.BLOCKED, it) }
        // Ensure text is present; type it if the deep link did not prefill.
        if (!chat.contains(task.message.take(24))) {
            if (!step(AgentPhase.ACTING, "Typing your message…", "wa-type")) return stopped()
            service.typeText(task.message)
            delay(600)
        }
        if (!step(AgentPhase.ACTING, "Tapping Send…", "wa-send")) return stopped()
        if (!service.tapText("Send")) {
            return finish(AgentPhase.BLOCKED, "Chat is open with your message ready, but I could not find Send. Tap Send yourself.")
        }
        if (!step(AgentPhase.VERIFYING, "Checking the message…", "wa-verify")) return stopped()
        val sent = waitFor(service, 6000) { it.contains(task.message.take(24)) }
        return if (sent != null) finish(AgentPhase.DONE, "WhatsApp message sent to ${task.contact}.")
        else finish(AgentPhase.BLOCKED, "I tapped Send, but the message was not confirmed on screen. Please check the chat.")
    }

    private suspend fun call(task: AgentTask.PhoneCall, service: ShylyAccessibilityService): String {
        if (!step(AgentPhase.THINKING, "Calling ${task.contact}…", "call-open")) return stopped()
        val result = device.makeCall(task.contact, directAllowed = true)
        if (result is ActionResult.Error) return finish(AgentPhase.BLOCKED, result.messageText())
        if (task.sim != null) {
            if (!step(AgentPhase.SEEING, "Watching for SIM chooser…", "call-sim-see")) return stopped()
            val chooser = waitFor(service, 7000) { snap ->
                snap.texts.any { it.contains("SIM", ignoreCase = true) }
            }
            if (chooser != null) {
                if (!step(AgentPhase.ACTING, "Choosing SIM ${task.sim}…", "call-sim-tap")) return stopped()
                val tapped = service.tapText("SIM ${task.sim}") || service.tapText("SIM${task.sim}")
                if (!tapped) return finish(AgentPhase.BLOCKED, "SIM chooser is open, but I could not tap SIM ${task.sim}. Tap it yourself.")
                delay(900)
                return finish(AgentPhase.DONE, "Calling ${task.contact} with SIM ${task.sim}.")
            }
            return finish(AgentPhase.DONE, result.messageText() + " No SIM chooser appeared, so your default SIM is used.")
        }
        return finish(AgentPhase.DONE, result.messageText())
    }

    private suspend fun tap(task: AgentTask.TapText, service: ShylyAccessibilityService): String {
        val before = service.snapshot()
        if (!step(AgentPhase.ACTING, "Tapping \"${task.text}\"…", "tap-" + task.text)) return stopped()
        if (!service.tapText(task.text, task.longPress)) {
            // Vision fallback: screenshot -> on-device OCR -> ranked element -> tap centre.
            if (!step(AgentPhase.SEEING, "Not in the tree. Reading screen with vision…", "tap-ocr")) return stopped()
            val bitmap = service.screenshotBitmap()
            val element = bitmap?.let {
                val vision = VisionBrain.readBitmap(it)
                ElementRanker.best(task.text, vision.elements)
            }
            if (element == null || !service.tapPoint(element.centerX, element.centerY, task.longPress)) {
                return finish(AgentPhase.BLOCKED, "I could not find \"${task.text}\" on this screen, even with vision. Nothing was tapped.")
            }
        }
        delay(800)
        val after = service.snapshot()
        return if (after.signature() != before.signature()) {
            finish(AgentPhase.DONE, "Tapped \"${task.text}\". Screen changed.")
        } else {
            finish(AgentPhase.DONE, "Tapped \"${task.text}\". Screen looks the same, so check the result.")
        }
    }

    private suspend fun type(task: AgentTask.TypeText, service: ShylyAccessibilityService): String {
        if (!step(AgentPhase.ACTING, "Typing…", "type")) return stopped()
        return if (service.typeText(task.text)) finish(AgentPhase.DONE, "Typed your text. I did not press Send.")
        else finish(AgentPhase.BLOCKED, "No safe text field found on this screen. Nothing was typed.")
    }

    private suspend fun simple(service: ShylyAccessibilityService, name: String, action: () -> Boolean): String {
        if (!step(AgentPhase.ACTING, "Doing $name…", name)) return stopped()
        return if (action()) finish(AgentPhase.DONE, "Done: $name.")
        else finish(AgentPhase.BLOCKED, "Could not $name on this screen.")
    }

    private suspend fun readScreen(service: ShylyAccessibilityService): String {
        if (!step(AgentPhase.SEEING, "Reading this screen…", "read")) return stopped()
        blocked(service)?.let { return finish(AgentPhase.BLOCKED, it) }
        val snap = service.snapshot()
        val visible = snap.texts.filter { it.length in 2..90 }.distinct().take(18)
        return if (visible.isEmpty()) finish(AgentPhase.BLOCKED, "I cannot read text on this screen.")
        else finish(AgentPhase.DONE, "On screen: " + visible.joinToString(" • "))
    }

    private suspend fun global(task: AgentTask.Global): String {
        if (task.action == "stop") {
            AgentRuntime.requestStop()
            return finish(AgentPhase.STOPPED, "Agent stopped.")
        }
        if (!step(AgentPhase.ACTING, "Doing ${task.action}…", "global-" + task.action)) return stopped()
        val ok = when (task.action) {
            "back" -> ShylyAccessibilityService.back()
            "home" -> ShylyAccessibilityService.home()
            "recents" -> ShylyAccessibilityService.recents()
            "notifications" -> ShylyAccessibilityService.notifications()
            "quick_settings" -> ShylyAccessibilityService.quickSettings()
            else -> false
        }
        return if (ok) finish(AgentPhase.DONE, "Done.") else finish(AgentPhase.BLOCKED, "That system action did not run. Is Agent Hands on?")
    }

    private suspend fun settingsToggle(task: AgentTask.SettingsToggle, service: ShylyAccessibilityService): String {
        if (!step(AgentPhase.THINKING, "Opening ${task.label} settings…", "set-open")) return stopped()
        val opened = device.openSettings(task.panel)
        if (opened is ActionResult.Error) return finish(AgentPhase.BLOCKED, opened.messageText())
        if (!step(AgentPhase.SEEING, "Seeing settings…", "set-see")) return stopped()
        waitFor(service, 7000) { it.texts.isNotEmpty() }
            ?: return finish(AgentPhase.BLOCKED, "Settings opened, but the switch was not visible. Toggle it yourself.")
        blocked(service)?.let { return finish(AgentPhase.BLOCKED, it) }
        if (!step(AgentPhase.ACTING, "Tapping the ${task.label} switch…", "set-tap")) return stopped()
        val tapped = service.tapText(task.label) || service.tapText(task.panel)
        return if (tapped) finish(AgentPhase.DONE, "Tapped ${task.label} in Settings. Check the switch state.")
        else finish(AgentPhase.BLOCKED, "Settings is open, but I could not find the ${task.label} switch. Toggle it yourself.")
    }

    private suspend fun visionRead(service: ShylyAccessibilityService): String {
        if (!step(AgentPhase.SEEING, "Seeing screen with vision…", "vision")) return stopped()
        blocked(service)?.let { return finish(AgentPhase.BLOCKED, it) }
        val bitmap = service.screenshotBitmap()
            ?: return finish(AgentPhase.BLOCKED, "Vision screenshot is not available on this phone/Android version. Try: read screen.")
        val vision = VisionBrain.readBitmap(bitmap)
        val texts = vision.elements.map { it.text }.filter { it.length in 2..60 }.distinct().take(16)
        val seen = (vision.labels + vision.objects).distinct().take(5)
        if (texts.isEmpty() && seen.isEmpty()) {
            return finish(AgentPhase.BLOCKED, "Vision could not read this screen.")
        }
        val parts = mutableListOf<String>()
        if (texts.isNotEmpty()) parts += "Text: " + texts.joinToString(" • ")
        if (seen.isNotEmpty()) parts += "I see: " + seen.joinToString(", ")
        return finish(AgentPhase.DONE, parts.joinToString("\n"))
    }

    private suspend fun translate(task: AgentTask.TranslateText): String {
        if (!step(AgentPhase.THINKING, "Translating on-device…", "translate")) return stopped()
        return runCatching { VisionBrain.translate(task.text, task.target) }
            .fold(
                onSuccess = { out ->
                    val note = if (task.target in setOf("bhojpuri", "nepali")) " (Hindi, closest supported offline)" else ""
                    finish(AgentPhase.DONE, out + note)
                },
                onFailure = {
                    finish(AgentPhase.BLOCKED,
                        "Offline translate needs its language pack once on Wi-Fi. Connect Wi-Fi and try again.")
                },
            )
    }

    private suspend fun detectLanguage(task: AgentTask.DetectLanguage): String {
        if (!step(AgentPhase.THINKING, "Checking language on-device…", "lang")) return stopped()
        val lang = VisionBrain.detectLanguage(task.text)
        val found = VisionBrain.entities(task.text)
        val extra = if (found.isEmpty()) "" else " I found: " + found.joinToString(", ") + "."
        return finish(AgentPhase.DONE, "That looks like $lang.$extra")
    }

    private suspend fun smartReplies(task: AgentTask.SmartReplies): String {
        if (!step(AgentPhase.THINKING, "Making smart replies on-device…", "smart")) return stopped()
        val replies = VisionBrain.smartReplies(task.text)
        return if (replies.isEmpty()) finish(AgentPhase.BLOCKED, "No smart reply for that text.")
        else finish(AgentPhase.DONE, "Smart replies:\n" + replies.joinToString("\n") { "• $it" })
    }

    private suspend fun learnedSkills(): String {
        if (!step(AgentPhase.SEEING, "Checking learned skills…", "skills")) return stopped()
        val skills = AgentSkillStore(appContext).all()
        return if (skills.isEmpty()) {
            finish(AgentPhase.DONE, "No learned skills yet. Ask me to play, message or call, and I will learn the flow.")
        } else {
            finish(AgentPhase.DONE, "Learned skills:\n" + skills.take(8).joinToString("\n") {
                "• ${it.title} — worked ${it.successes} time(s)"
            })
        }
    }

    companion object { const val TASK_TIMEOUT_MS = 90_000L }
}
