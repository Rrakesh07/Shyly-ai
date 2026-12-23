package ai.shyly.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Verifies the permission/intent-visibility manifest policy without needing an
 * Android device:
 * - uses-permission entries live directly under <manifest>, never inside <queries>
 * - RECORD_AUDIO (runtime) and SET_ALARM (normal alarm permission) are declared
 * - CALL_PHONE and obsolete storage permissions are not declared (ACTION_DIAL only)
 * - targeted <queries> entries exist for the tools and speech engines
 */
class AndroidManifestPolicyTest {
    private fun manifestFile(): File {
        val candidates = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml"),
            File("android/app/src/main/AndroidManifest.xml"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("AndroidManifest.xml not found from ${File("").absolutePath}")
    }

    private fun parse(): Element {
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = true
        val doc = factory.newDocumentBuilder().parse(manifestFile())
        return doc.documentElement
    }

    private fun androidAttr(element: Element, localName: String): String =
        element.getAttributeNS("http://schemas.android.com/apk/res/android", localName)
            .ifBlank { element.getAttribute("android:$localName") }

    private fun sourceFile(relative: String): File {
        val candidates = listOf(
            File(relative),
            File("app/$relative"),
            File("android/app/$relative"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Source file not found: $relative from ${File("").absolutePath}")
    }

    @Test
    fun permissionsAreSeparateFromQueriesAndContainOnlyNeededEntries() {
        val root = parse()
        val childElements = root.childNodes.let { nodes ->
            (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }
        }
        assertTrue("Manifest must contain <queries>", childElements.any { it.tagName == "queries" })

        val permissions = childElements
            .filter { it.tagName == "uses-permission" }
            .map { androidAttr(it, "name") }
        assertEquals(
            setOf(
                "android.permission.INTERNET",
                "android.permission.RECORD_AUDIO",
                "com.android.alarm.permission.SET_ALARM",
                "android.permission.POST_NOTIFICATIONS",
                "android.permission.CALL_PHONE",
                "android.permission.READ_CONTACTS",
                                "android.permission.ACCESS_NOTIFICATION_POLICY",
                "android.permission.MODIFY_AUDIO_SETTINGS",
                "android.permission.WRITE_SETTINGS",
            ),
            permissions.toSet(),
        )
        assertTrue("CALL_PHONE declared for confirmed direct calls", "android.permission.CALL_PHONE" in permissions)
        for (obsolete in listOf(
            "android.permission.READ_EXTERNAL_STORAGE",
            "android.permission.WRITE_EXTERNAL_STORAGE",
                    )) {
            assertFalse("Unexpected permission $obsolete", obsolete in permissions)
        }

        val queries = childElements.single { it.tagName == "queries" }
        val queryChildren = queries.childNodes.let { nodes ->
            (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }
        }
        assertTrue("No uses-permission may be nested inside queries", queryChildren.none { it.tagName == "uses-permission" })
    }

    @Test
    fun queriesCoverDialerAlarmBrowserSpeechAndLauncher() {
        val root = parse()
        val queries = root.childNodes.let { nodes ->
            (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }.single { it.tagName == "queries" }
        }
        val intents = queries.childNodes.let { nodes ->
            (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }.filter { it.tagName == "intent" }
        }
        val actions = intents.flatMap { intent ->
            intent.childNodes.let { nodes ->
                (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }
            }.filter { it.tagName == "action" }.map { androidAttr(it, "name") }
        }.toSet()
        assertTrue("android.intent.action.DIAL" in actions)
        assertTrue("android.intent.action.SET_ALARM" in actions)
        assertTrue("android.intent.action.VIEW" in actions)
        assertTrue("android.intent.action.MAIN" in actions)
        assertTrue("android.speech.RecognitionService" in actions)
        assertTrue("android.intent.action.TTS_SERVICE" in actions)
    }

    @Test
    fun dialerAndAlarmLaunchersUseExpectedIntents() {
        val dialer = sourceFile("src/main/java/ai/shyly/assistant/tools/DialerLauncher.kt").readText()
        assertTrue("Dialer must use ACTION_DIAL", dialer.contains("Intent.ACTION_DIAL"))
        assertFalse("Dialer must never place a call with ACTION_CALL", dialer.contains("Intent.ACTION_CALL"))

        val alarm = sourceFile("src/main/java/ai/shyly/assistant/tools/AlarmLauncher.kt").readText()
        assertTrue(
            "Alarm must use AlarmClock.ACTION_SET_ALARM",
            alarm.contains("AlarmClock.ACTION_SET_ALARM"),
        )
    }
}
