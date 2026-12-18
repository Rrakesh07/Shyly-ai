package ai.shyly.assistant.data.memory

import ai.shyly.assistant.language.AssistantLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantMemoryTest {

    @Test
    fun defaultsAreOffAndDecodeIsFailSafe() {
        val memory = AssistantMemory()
        assertFalse(memory.enabled)
        assertEquals("", memory.preferredLanguageTag)
        assertTrue(memory.facts.isEmpty())
        assertEquals(memory, AssistantMemory.decode(null))
        assertEquals(memory, AssistantMemory.decode("not json"))
        assertEquals(memory, AssistantMemory.decode("{}"))
    }

    @Test
    fun encodeDecodeRoundTripsEnabledLanguageAndFacts() {
        val original = AssistantMemory(
            enabled = true,
            preferredLanguageTag = "ne",
            facts = linkedMapOf("City" to "Kathmandu", "Name" to "Rakesh"),
        )
        val restored = AssistantMemory.decode(original.encode())
        assertTrue(restored.enabled)
        assertEquals("ne", restored.preferredLanguageTag)
        assertEquals(AssistantLanguage.NEPALI, restored.preferredLanguage())
        assertEquals(mapOf("City" to "Kathmandu", "Name" to "Rakesh"), restored.facts)
    }

    @Test
    fun sanitizeTrimsBoundsAndEnforcesLimits() {
        val dirty = linkedMapOf(
            "  City  " to "  Kathmandu  ",
            "" to "ignored",
            "Empty" to "   ",
            "x".repeat(60) to "y".repeat(300),
        )
        val clean = AssistantMemory(enabled = true, preferredLanguageTag = "hi", facts = dirty).sanitized()
        assertEquals(mapOf("City" to "Kathmandu", "x".repeat(40) to "y".repeat(240)), clean.facts)

        val many = (0 until 80).associate { "key$it" to "value$it" }
        val limited = AssistantMemory(facts = many).sanitized()
        assertEquals(AssistantMemory.MAX_FACTS, limited.facts.size)
    }

    @Test
    fun unknownLanguageFallsBackToAuto() {
        val clean = AssistantMemory(preferredLanguageTag = "fr").sanitized()
        assertEquals("", clean.preferredLanguageTag)
        assertEquals(AssistantLanguage.UNKNOWN, clean.preferredLanguage())
    }

    @Test
    fun disabledMemoryIgnoresStoredLanguagePreference() {
        val disabled = AssistantMemory(
            enabled = false,
            preferredLanguageTag = "hi",
            facts = mapOf("City" to "Kathmandu"),
        )
        assertEquals(AssistantLanguage.UNKNOWN, disabled.preferredLanguage())
        assertEquals(AssistantLanguage.HINDI, disabled.copy(enabled = true).preferredLanguage())
    }

    @Test
    fun withFactAddsEditsRenamesAndRemovesWithoutSilentDuplicates() {
        val initial = AssistantMemory(enabled = true)
        val added = initial.withFact(" City ", " Kathmandu ")
        assertEquals(mapOf("City" to "Kathmandu"), added.facts)

        val edited = added.withFact("City", "Pokhara", replacingKey = "City")
        assertEquals(mapOf("City" to "Pokhara"), edited.facts)

        val renamed = edited.withFact("Home city", "Pokhara", replacingKey = "City")
        assertEquals(mapOf("Home city" to "Pokhara"), renamed.facts)

        val removedDraft = renamed.copy(facts = renamed.facts - "Home city")
        assertTrue(removedDraft.facts.isEmpty())
    }

    @Test
    fun validationRejectsEmptyOversizedDuplicateAndOverflowFacts() {
        assertNotNull(AssistantMemory.validateFact(emptyMap(), " ", "value"))
        assertNotNull(AssistantMemory.validateFact(emptyMap(), "x".repeat(41), "value"))
        assertNotNull(AssistantMemory.validateFact(emptyMap(), "key", " "))
        assertNotNull(AssistantMemory.validateFact(emptyMap(), "key", "v".repeat(241)))
        assertNotNull(AssistantMemory.validateFact(emptyMap(), "bad\u0007key", "value"))
        assertNotNull(AssistantMemory.validateFact(emptyMap(), "key", "bad\u0007value"))

        val facts = mapOf("City" to "Kathmandu")
        assertNotNull("Adding a duplicate key without edit mode must fail",
            AssistantMemory.validateFact(facts, "City", "Pokhara"))
        assertNull("Editing the same key is allowed",
            AssistantMemory.validateFact(facts, "City", "Pokhara", replacingKey = "City"))
        assertNull("Renaming via edit is allowed",
            AssistantMemory.validateFact(facts, "Town", "Pokhara", replacingKey = "City"))
        assertNotNull("Renaming onto another existing key collides",
            AssistantMemory.validateFact(mapOf("City" to "A", "Town" to "B"), "Town", "C", replacingKey = "City"))

        val full = (0 until AssistantMemory.MAX_FACTS).associate { "k$it" to "v$it" }
        assertNotNull(AssistantMemory.validateFact(full, "new", "value"))
        assertNull(
            "Editing an existing fact at the cap is allowed",
            AssistantMemory.validateFact(full, "k0", "updated", replacingKey = "k0"),
        )
        assertNull(
            "Renaming an existing fact at the cap is allowed",
            AssistantMemory.validateFact(full, "renamed", "updated", replacingKey = "k0"),
        )
    }
}
