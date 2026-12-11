package ai.shyly.assistant.ui.explore

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExplorePromptBuilderTest {
    @Test fun codingPromptsCoverSupportedLanguagesAndPreserveTheUserTask() {
        assertEquals(listOf("Kotlin", "Java", "Python", "JavaScript", "C++", "HTML/CSS"), ExplorePromptBuilder.codingLanguages)
        ExplorePromptBuilder.codingLanguages.forEach { language ->
            val prompt = ExplorePromptBuilder.build(ExploreFeature.CODING, "Please explain this function", language)
            assertTrue(prompt.contains(language))
            assertTrue(prompt.contains("fenced code blocks"))
            assertTrue(prompt.endsWith("Please explain this function"))
        }
    }

    @Test fun writingLearningSummaryTranslationAndGeneralPromptsAreRealRequests() {
        assertEquals(7, ExplorePromptBuilder.writingTasks.size)
        assertEquals(6, ExplorePromptBuilder.learningModes.size)
        assertTrue(ExplorePromptBuilder.build(ExploreFeature.WRITING, "Draft this email", "Email").contains("audience and tone"))
        assertTrue(ExplorePromptBuilder.build(ExploreFeature.LEARNING, "Teach recursion", "Worked examples").contains("Worked examples"))
        assertTrue(ExplorePromptBuilder.build(ExploreFeature.SUMMARIZER, "Source text").contains("Source text"))
        assertTrue(ExplorePromptBuilder.build(ExploreFeature.TRANSLATOR, "Good morning", targetLanguage = "Japanese").contains("Japanese"))
        assertEquals("What is the capital of Peru?", ExplorePromptBuilder.build(ExploreFeature.GENERAL, "What is the capital of Peru?"))
        assertEquals("", ExplorePromptBuilder.build(ExploreFeature.GENERAL, "  "))
    }
}
