package ai.shyly.assistant.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentPremiumTest {
    @Test fun brainCommandsParse() {
        assertTrue(AgentPlanner.parse("translate hello friend to Hindi") is AgentTask.TranslateText)
        assertEquals("hindi", (AgentPlanner.parse("translate hello to hindi") as AgentTask.TranslateText).target)
        assertTrue(AgentPlanner.parse("what language is namaste") is AgentTask.DetectLanguage)
        assertTrue(AgentPlanner.parse("smart replies for I am late") is AgentTask.SmartReplies)
        assertTrue(AgentPlanner.parse("vision read screen") is AgentTask.VisionRead)
        assertTrue(AgentPlanner.parse("learned skills") is AgentTask.LearnedSkills)
    }
    @Test fun elementRankerPicksExact() {
        val els = listOf(
            VisionElement("Send money", 0, 0, 100, 40, 0.9f),
            VisionElement("Send", 0, 100, 120, 160, 0.8f),
            VisionElement("Cancel", 0, 200, 120, 260, 1f),
        )
        assertEquals("Send", ElementRanker.best("send", els)?.text)
        assertEquals(null, ElementRanker.best("xyzqq", els))
    }
    @Test fun learnedSkillMergeAndCodec() {
        val merged = LearnedSkill.merge(emptyList(), "Play on YouTube", listOf("open", "tap"))
        val again = LearnedSkill.merge(merged, "Play on YouTube", listOf("open", "tap", "verify"))
        assertEquals(1, again.size); assertEquals(2, again[0].successes)
        assertEquals(again[0], LearnedSkill.decode(again[0].encode()))
    }
}
