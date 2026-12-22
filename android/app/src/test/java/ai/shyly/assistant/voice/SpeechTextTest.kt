package ai.shyly.assistant.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechTextTest {
    @Test fun chunksAreSentenceSized() {
        val text = (1..12).joinToString(" ") { "This is sentence number $it of the reply." }
        val chunks = splitForSpeech(text)
        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.length <= MAX_SPEECH_CHUNK_CHARS })
        assertEquals(text, chunks.joinToString(" "))
    }

    @Test fun dandaSplitsHindiAndNepaliSentences() {
        val chunks = splitForSpeech("मेरो नाम राहुल हो। म काठमाडौंमा बस्छु। तपाईं कस्तो हुनुहुन्छ?", maxChunkChars = 24)
        assertEquals(3, chunks.size)
        assertTrue(chunks[0].endsWith("।"))
    }

    @Test fun markdownStrippedWithoutCorruptingWords() {
        val chunks = splitForSpeech(
            "## Result\nUse **snake_case** and a_b * c in [the docs](https://example.com).",
        )
        assertEquals(
            listOf("Result Use snake_case and a_b * c in the docs."),
            chunks,
        )
    }

    @Test fun longSentenceSplitsAtClauseOrWordBoundaries() {
        val text = "word ".repeat(200).trim() + "."
        val chunks = splitForSpeech(text, maxChunkChars = 100)
        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.length <= 100 })
        assertEquals(text, chunks.joinToString(" "))
    }

    @Test fun blankAndCodeOnlyText() {
        assertEquals(emptyList<String>(), splitForSpeech("   "))
        assertEquals(listOf("Code sample omitted."), splitForSpeech("```kotlin\nval x = 1\n```"))
    }
}
