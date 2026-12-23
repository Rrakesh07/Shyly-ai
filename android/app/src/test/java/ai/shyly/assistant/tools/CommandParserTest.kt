package ai.shyly.assistant.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandParserTest {

    private fun parse(text: String): ParsedCommand =
        CommandParser.parse(text) ?: throw AssertionError("Expected a command for: $text")

    @Test
    fun openAppEnglishRomanAndDevanagari() {
        val en = parse("open youtube")
        assertEquals("open_app", en.toolName)
        assertEquals("youtube", en.args["name"])
        assertFalse(en.confirmationRequired)
        assertEquals("playful", en.moodHint)

        assertEquals("whatsapp", parse("whatsapp kholo").args["name"])
        assertEquals("whatsapp", parse("open whatsapp app").args["name"])
        assertEquals("यूट्यूब", parse("यूट्यूब खोलो").args["name"])
        assertEquals("spotify", parse("please open spotify").args["name"])
    }

    @Test
    fun openPackageAndWebsiteKeepExistingConfirmedTools() {
        val pkg = parse("open com.whatsapp")
        assertEquals("launch_app", pkg.toolName)
        assertEquals("com.whatsapp", pkg.args["packageName"])
        assertTrue(pkg.confirmationRequired)

        val web = parse("open example.com")
        assertEquals("open_website", web.toolName)
        assertEquals("https://example.com", web.args["url"])
        assertTrue(web.confirmationRequired)
    }

    @Test
    fun playMediaServicesAndLanguages() {
        val spotify = parse("play kesariya on spotify")
        assertEquals("play_media", spotify.toolName)
        assertEquals("kesariya", spotify.args["query"])
        assertEquals("spotify", spotify.args["service"])
        assertFalse(spotify.confirmationRequired)

        assertEquals("youtube", parse("kesariya bajao").args["service"])
        assertEquals("kesariya", parse("youtube par kesariya chalao").args["query"])
        assertEquals("केसरिया", parse("केसरिया बजाऊ").args["query"])
        assertEquals("ytmusic", parse("play kesariya on yt music").args["service"])
        // "youtube chalao" opens the app instead of playing a song named youtube.
        assertEquals("open_app", parse("youtube chalao").toolName)
    }

    @Test
    fun callRequiresConfirmationAndDirectIsExplicit() {
        val call = parse("call Rahul")
        assertEquals("make_call", call.toolName)
        assertEquals("rahul", call.args["target"])
        assertEquals(false, call.args["direct"])
        assertTrue(call.confirmationRequired)

        assertEquals("rahul", parse("Rahul ko call karo").args["target"])
        assertEquals("राहुल", parse("राहुल लाई फोन गर्नुहोस्").args["target"])
        assertEquals("+977 9812345678", parse("call +977 9812345678").args["target"])
        assertEquals(true, parse("directly call Rahul").args["direct"])
    }

    @Test
    fun messageSmsAndWhatsapp() {
        val sms = parse("message Rahul saying hello there")
        assertEquals("send_message", sms.toolName)
        assertEquals("rahul", sms.args["contact"])
        assertEquals("hello there", sms.args["message"])
        assertEquals("sms", sms.args["app"])
        assertTrue(sms.confirmationRequired)

        assertEquals("whatsapp", parse("whatsapp Rahul hello").args["app"])
        assertEquals("namaste", parse("Rahul lai message pathau namaste").args["message"])
        val devanagari = parse("राहुल को म्यासेज पठाऊ नमस्ते")
        assertEquals("राहुल", devanagari.args["contact"])
        assertEquals("नमस्ते", devanagari.args["message"])
    }

    @Test
    fun flashlightVolumeBrightnessAndPanels() {
        assertEquals("on", parse("torch on karo").args["value"])
        assertEquals("off", parse("flashlight band karo").args["value"])
        assertEquals("on", parse("टर्च जलाओ").args["value"])
        assertEquals("off", parse("टर्च बन्द गर").args["value"])

        assertEquals("up", parse("volume up").args["value"])
        assertEquals("up", parse("awaaz badhao").args["value"])
        assertEquals("50", parse("volume 50 percent").args["value"])
        assertEquals("mute", parse("awaaz band karo").args["value"])
        assertEquals("down", parse("आवाज कम गर").args["value"])

        val brightness = parse("brightness 70 percent")
        assertEquals("set_brightness", brightness.toolName)
        assertEquals(70, brightness.args["percent"])
        assertTrue(brightness.confirmationRequired)
        assertEquals("up", parse("brightness badhao").args["value"])

        val wifi = parse("wifi on karo")
        assertEquals("device_control", wifi.toolName)
        assertEquals("wifi", wifi.args["setting"])
        assertEquals("on", wifi.args["value"])
        assertEquals("open", parse("bluetooth settings kholo").args["value"])
        assertFalse(wifi.confirmationRequired)
    }

    @Test
    fun alarmAndTimerTimeParsing() {
        val alarm = parse("set alarm at 7:30 am")
        assertEquals("set_alarm", alarm.toolName)
        assertEquals(7, alarm.args["hour"])
        assertEquals(30, alarm.args["minute"])
        assertTrue(alarm.confirmationRequired)

        assertEquals(7, parse("alarm lagao saat baje subah").args["hour"])
        assertEquals(7, parse("अलार्म लगाऊ ७ बजे बिहान").args["hour"])
        assertEquals(21, parse("alarm at 9 pm").args["hour"])
        assertEquals(0, parse("alarm at 12 am").args["hour"])

        assertEquals(300, parse("timer for 5 minutes").args["durationSeconds"])
        assertEquals(300, parse("paanch minute ka timer lagao").args["durationSeconds"])
        assertEquals(10, parse("टाइमर १० सेकेन्ड").args["durationSeconds"])
        assertEquals(5400, parse("timer 1 hour 30 minutes").args["durationSeconds"])
        assertEquals("set_timer", parse("timer for 5 minutes").toolName)
    }

    @Test
    fun copyShareCameraNavigateInfoAndMediaKeys() {
        val copy = parse("copy hello world")
        assertEquals("quick_action", copy.toolName)
        assertEquals("copy", copy.args["action"])
        assertEquals("hello world", copy.args["value"])
        assertFalse(copy.confirmationRequired)

        val share = parse("share this: namaste")
        assertEquals("share_text", share.toolName)
        assertEquals("namaste", share.args["text"])
        assertTrue(share.confirmationRequired)

        assertEquals("camera", parse("open camera").args["action"])
        assertEquals("camera", parse("क्यामेरा खोलो").args["action"])
        assertEquals("pokhara", parse("navigate to Pokhara").args["value"])
        assertEquals("pokhara", parse("Pokhara ka rasta dikhao").args["value"])

        assertEquals("battery", parse("battery kitni hai").args["kind"])
        assertEquals("battery", parse("ब्याट्री कति छ").args["kind"])
        assertEquals("storage", parse("storage kitna hai").args["kind"])
        assertEquals("ram", parse("ram status").args["kind"])
        assertEquals("calm", parse("battery kitni hai").moodHint)

        assertEquals("pause", parse("pause").args["value"])
        assertEquals("next", parse("next song").args["value"])
        assertEquals("next", parse("agla gaana").args["value"])
    }

    @Test
    fun ordinaryChatAndQuestionsDoNotParse() {
        assertNull(CommandParser.parse(""))
        assertNull(CommandParser.parse("hello"))
        assertNull(CommandParser.parse("what is youtube"))
        assertNull(CommandParser.parse("how to open youtube"))
        assertNull(CommandParser.parse("tell me a joke"))
        assertNull(CommandParser.parse("wifi password kya hai"))
        assertNull(CommandParser.parse("message Rahul"))
        assertNull(CommandParser.parse("youtube"))
    }

    @Test
    fun clockAndDurationHelpers() {
        assertEquals(19 to 45, CommandParser.parseClockTime("7:45 pm"))
        assertEquals(7 to 0, CommandParser.parseClockTime("saat baje"))
        assertNull(CommandParser.parseClockTime("25:00"))
        assertNull(CommandParser.parseClockTime("7:99"))
        assertEquals(90, CommandParser.parseDurationSeconds("90 seconds"))
        assertEquals(120, CommandParser.parseDurationSeconds("dui minute"))
        assertNull(CommandParser.parseDurationSeconds("timer lagao"))
        assertNull(CommandParser.parseDurationSeconds("25 hours"))
    }
}
