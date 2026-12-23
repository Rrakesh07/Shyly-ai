package ai.shyly.assistant.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechLanguageMatcherTest {
    private fun voice(name: String, tag: String) = VoiceChoice(name, tag, "$tag · $name")

    private val voices = listOf(
        voice("en-gb-1", "en-GB"),
        voice("en-us-1", "en-US"),
        voice("hi-in-1", "hi-IN"),
        voice("ne-np-1", "ne-NP"),
        voice("fr-fr-1", "fr-FR"),
    )

    @Test fun compactUiTagsMatchRegionQualifiedEngineVoices() {
        assertTrue(SpeechLanguageMatcher.matchesLanguage("hi-IN", "hi"))
        assertTrue(SpeechLanguageMatcher.matchesLanguage("ne_NP", "NE"))
        assertTrue(SpeechLanguageMatcher.matchesLanguage("en-US", "en"))
        assertFalse(SpeechLanguageMatcher.matchesLanguage("hi-IN", "ne"))
        assertFalse(SpeechLanguageMatcher.matchesLanguage("", "en"))

        assertTrue(SpeechLanguageMatcher.isLanguageSupported("hi", listOf("en-US", "hi-IN")))
        assertFalse(SpeechLanguageMatcher.isLanguageSupported("ne", listOf("en-US", "hi-IN")))
        // Blank is the device default and is always allowed.
        assertTrue(SpeechLanguageMatcher.isLanguageSupported("", emptyList()))
    }

    @Test fun languageOnlySelectionChoosesAnInstalledRegionalVoice() {
        assertEquals(
            "hi-in-1",
            SpeechLanguageMatcher.selectVoice(voices, "", "hi", "en-US")?.name,
        )
        assertEquals(
            "ne-np-1",
            SpeechLanguageMatcher.selectVoice(voices, "", "ne", "en-US")?.name,
        )
    }

    @Test fun sameLanguagePrefersDefaultRegionAndIsDeterministic() {
        assertEquals(
            "en-us-1",
            SpeechLanguageMatcher.selectVoice(voices, "", "en", "en-US")?.name,
        )
        assertEquals(
            "en-gb-1",
            SpeechLanguageMatcher.selectVoice(voices, "", "en", "en-GB")?.name,
        )
        // Neither regional English voice matches the default locale, so the
        // alphabetical fallback must still be stable.
        val reversed = voices.reversed()
        assertEquals(
            SpeechLanguageMatcher.selectVoice(voices, "", "en", "de-DE")?.name,
            SpeechLanguageMatcher.selectVoice(reversed, "", "en", "de-DE")?.name,
        )
    }

    @Test fun explicitVoiceNameWinsEvenOverLanguagePreference() {
        assertEquals(
            "hi-in-1",
            SpeechLanguageMatcher.selectVoice(voices, "hi-in-1", "en", "en-US")?.name,
        )
        // An unavailable saved voice name falls through to language matching.
        assertEquals(
            "ne-np-1",
            SpeechLanguageMatcher.selectVoice(voices, "deleted-voice", "ne", "en-US")?.name,
        )
    }

    @Test fun settingsOnlyOfferAssistantLanguages() {
        assertEquals(listOf("", "en", "hi", "ne", "bho"), SpeechLanguageMatcher.assistantLanguageTags())
        assertTrue(SpeechLanguageMatcher.isAssistantLanguageTag(""))
        assertTrue(SpeechLanguageMatcher.isAssistantLanguageTag("ne-NP"))
        assertFalse(SpeechLanguageMatcher.isAssistantLanguageTag("fr-FR"))
        assertEquals(
            listOf("en-gb-1", "en-us-1", "hi-in-1", "ne-np-1"),
            SpeechLanguageMatcher.assistantVoices(voices).map { it.name },
        )
    }

    @Test fun missingLanguageNeverSubstitutesAnotherLanguageVoice() {
        // A reply in a language with no installed voice must not be read by
        // a different language's voice.
        assertNull(SpeechLanguageMatcher.selectVoice(voices, "", "ja", "en-US"))
        // No language specified: device-default fallback still applies.
        assertEquals(
            "en-us-1",
            SpeechLanguageMatcher.selectVoice(voices, "", "", "en-US")?.name,
        )
        // No requested or default voice exists: let Android keep its default.
        assertNull(SpeechLanguageMatcher.selectVoice(voices, "", "ja", "ko-KR"))
        assertNull(SpeechLanguageMatcher.selectVoice(emptyList(), "", "hi", "en-US"))
    }

    @Test fun bhojpuriFallsBackToDisclosedHindiVoiceOnly() {
        // No Bhojpuri voice installed: the Hindi (same-script) voice reads
        // Bhojpuri text, and the substitution is disclosed, never labelled
        // as a Bhojpuri voice.
        val selected = SpeechLanguageMatcher.selectVoice(voices, "", "bho", "en-US")
        assertEquals("hi-in-1", selected?.name)
        assertTrue(SpeechLanguageMatcher.isFallbackVoice("bho", selected!!.languageTag))
        val note = SpeechLanguageMatcher.fallbackVoiceNote("bho", selected.languageTag)
        assertTrue(note!!.contains("Hindi voice"))
        assertTrue(note.contains("No Bhojpuri voice"))
        // A real Bhojpuri voice, when the engine reports one, wins outright.
        val withBhojpuri = voices + voice("bho-in-1", "bho-IN")
        assertEquals(
            "bho-in-1",
            SpeechLanguageMatcher.selectVoice(withBhojpuri, "", "bho", "en-US")?.name,
        )
        assertFalse(SpeechLanguageMatcher.isFallbackVoice("bho", "bho-IN"))
        assertNull(SpeechLanguageMatcher.fallbackVoiceNote("bho", "bho-IN"))
        // Without Hindi either, no other language is substituted.
        assertNull(SpeechLanguageMatcher.selectVoice(
            listOf(voice("en-us-1", "en-US")), "", "bho", "en-US",
        ))
        assertTrue(SpeechLanguageMatcher.isAssistantLanguageTag("bho"))
        assertEquals(
            listOf("bho-in-1"),
            SpeechLanguageMatcher.assistantVoices(withBhojpuri)
                .filter { it.languageTag.startsWith("bho") }.map { it.name },
        )
    }
}
