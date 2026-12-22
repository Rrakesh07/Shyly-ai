package ai.shyly.assistant.language

import org.junit.Assert.assertEquals
import org.junit.Test

class LanguageDetectorTest {
    @Test
    fun detectsEnglish() {
        assertEquals(AssistantLanguage.ENGLISH, LanguageDetector.detect("What is the weather today?"))
        assertEquals(AssistantLanguage.ENGLISH, LanguageDetector.detect("Open YouTube and search for Python tutorials"))
    }

    @Test
    fun detectsHindiRoman() {
        assertEquals(AssistantLanguage.HINDI, LanguageDetector.detect("Mujhe nahi pata, kya karna hai?"))
        assertEquals(AssistantLanguage.HINDI, LanguageDetector.detect("Aap kaise ho?"))
    }

    @Test
    fun detectsNepaliRoman() {
        assertEquals(AssistantLanguage.NEPALI, LanguageDetector.detect("Tapaai kasto हुनुहुन्छ?"))
        assertEquals(AssistantLanguage.NEPALI, LanguageDetector.detect("Malai khana chahinchha"))
    }

    @Test
    fun detectsDevanagariWithHints() {
        assertEquals(AssistantLanguage.HINDI, LanguageDetector.detect("मुझे नहीं पता क्या करना है"))
        assertEquals(AssistantLanguage.NEPALI, LanguageDetector.detect("मलाई थाहा छैन के गर्ने"))
    }

    @Test
    fun unknownForBlankOrSymbols() {
        assertEquals(AssistantLanguage.UNKNOWN, LanguageDetector.detect(""))
        assertEquals(AssistantLanguage.UNKNOWN, LanguageDetector.detect("123 !!!"))
    }

    @Test
    fun manualPreferenceIsStickyOverDetection() {
        assertEquals(
            AssistantLanguage.NEPALI,
            LanguageDetector.resolvePreferred(AssistantLanguage.NEPALI, AssistantLanguage.UNKNOWN),
        )
        // An explicit manual choice holds even for a plain-English-looking
        // or Roman-script message; detection decides only in Auto mode.
        assertEquals(
            AssistantLanguage.NEPALI,
            LanguageDetector.resolvePreferred(AssistantLanguage.NEPALI, AssistantLanguage.ENGLISH),
        )
        assertEquals(
            AssistantLanguage.HINDI,
            LanguageDetector.resolvePreferred(AssistantLanguage.UNKNOWN, AssistantLanguage.HINDI),
        )
    }

    @Test
    fun sharedHindiNepaliWordsDoNotForceNepali() {
        // खाना/आज/पानी are common Hindi too: never Nepali on that alone.
        assertEquals(AssistantLanguage.UNKNOWN, LanguageDetector.detect("खाना खाया?"))
        assertEquals(AssistantLanguage.HINDI, LanguageDetector.detect("आज खाना खाया है"))
        assertEquals(AssistantLanguage.HINDI, LanguageDetector.detect("पानी चाहिए"))
    }

    @Test
    fun nepaliMarkersDetectDevanagariAndRoman() {
        assertEquals(AssistantLanguage.NEPALI, LanguageDetector.detect("मेरो नाम राहुल हो"))
        assertEquals(AssistantLanguage.NEPALI, LanguageDetector.detect("म तपाईंको साथी हो"))
        assertEquals(AssistantLanguage.NEPALI, LanguageDetector.detect("Mero naam Rahul ho"))
        assertEquals(AssistantLanguage.HINDI, LanguageDetector.detect("Mera naam Rahul hai"))
    }

    @Test
    fun equalHindiNepaliEvidenceIsInconclusiveNotEnglish() {
        assertEquals(AssistantLanguage.UNKNOWN, LanguageDetector.detect("hai cha"))
    }

    @Test
    fun speechLanguageFollowsReplyTextThenHints() {
        // Hindi reply is spoken as Hindi even if the manual setting is English.
        assertEquals(
            AssistantLanguage.HINDI,
            LanguageDetector.speechLanguageFor(
                "मुझे नहीं पता क्या करना है",
                current = AssistantLanguage.ENGLISH,
                manual = AssistantLanguage.ENGLISH,
            ),
        )
        // English reply is not read by a Hindi voice.
        assertEquals(
            AssistantLanguage.ENGLISH,
            LanguageDetector.speechLanguageFor(
                "It is sunny today.",
                current = AssistantLanguage.HINDI,
                manual = AssistantLanguage.HINDI,
            ),
        )
        // Inconclusive Devanagari falls back to current, then manual,
        // then a Devanagari voice instead of the device default.
        assertEquals(
            AssistantLanguage.NEPALI,
            LanguageDetector.speechLanguageFor("राहुल काठमाडौं", current = AssistantLanguage.NEPALI),
        )
        assertEquals(
            AssistantLanguage.HINDI,
            LanguageDetector.speechLanguageFor("राहुल काठमाडौं"),
        )
        assertEquals(
            AssistantLanguage.UNKNOWN,
            LanguageDetector.speechLanguageFor("123 !!!"),
        )
    }

    @Test
    fun tagsParse() {
        assertEquals(AssistantLanguage.ENGLISH, AssistantLanguage.fromTag("en-US"))
        assertEquals(AssistantLanguage.HINDI, AssistantLanguage.fromTag("hi_IN"))
        assertEquals(AssistantLanguage.NEPALI, AssistantLanguage.fromTag("ne"))
        assertEquals(AssistantLanguage.UNKNOWN, AssistantLanguage.fromTag("fr-FR"))
        assertEquals(AssistantLanguage.UNKNOWN, AssistantLanguage.fromTag(null))
    }

    @Test
    fun bestMatchPicksFirstSupported() {
        assertEquals(AssistantLanguage.HINDI, AssistantLanguage.bestMatch(listOf("fr-FR", "hi-IN", "en-US")))
        assertEquals(AssistantLanguage.UNKNOWN, AssistantLanguage.bestMatch(listOf("fr-FR", "de-DE")))
    }
}
