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
    fun preferredWinsWhenDetectionIsUnknown() {
        assertEquals(
            AssistantLanguage.NEPALI,
            LanguageDetector.resolvePreferred(AssistantLanguage.NEPALI, AssistantLanguage.UNKNOWN),
        )
        assertEquals(
            AssistantLanguage.HINDI,
            LanguageDetector.resolvePreferred(AssistantLanguage.NEPALI, AssistantLanguage.HINDI),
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
