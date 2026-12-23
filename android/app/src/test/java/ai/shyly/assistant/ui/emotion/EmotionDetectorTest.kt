package ai.shyly.assistant.ui.emotion

import ai.shyly.assistant.assistant.OrbEmotion
import ai.shyly.assistant.ui.orb.MascotMood
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EmotionDetectorTest {

    @Test
    fun englishOutfitKeywords() {
        assertEquals(MascotMood.MUSIC, EmotionDetector.detectMood("Play some relaxing music"))
        assertEquals(MascotMood.VIDEO, EmotionDetector.detectMood("Open YouTube and search tech reviews"))
        assertEquals(MascotMood.SECURITY, EmotionDetector.detectMood("Unlock the front door"))
        assertEquals(MascotMood.CONTROLLER, EmotionDetector.detectMood("Turn on the flashlight"))
        assertEquals(MascotMood.CONTROLLER, EmotionDetector.detectMood("Open settings"))
        assertEquals(MascotMood.SLEEPY, EmotionDetector.detectMood("Good night, time to sleep"))
    }

    @Test
    fun hindiNepaliBhojpuriKeywords() {
        assertEquals(MascotMood.MUSIC, EmotionDetector.detectMood("gaana bajau"))
        assertEquals(MascotMood.MUSIC, EmotionDetector.detectMood("गाना बजाऊ"))
        assertEquals(MascotMood.MUSIC, EmotionDetector.detectMood("मलाई गीत सुनाऊ"))
        assertEquals(MascotMood.SECURITY, EmotionDetector.detectMood("ताला खोलो"))
        assertEquals(MascotMood.SECURITY, EmotionDetector.detectMood("ढोका को ताला खोल"))
        assertEquals(MascotMood.CONTROLLER, EmotionDetector.detectMood("टर्च बाल"))
        assertEquals(MascotMood.SLEEPY, EmotionDetector.detectMood("शुभ रात्रि"))
        assertEquals(MascotMood.HAPPY, EmotionDetector.detectMood("धेरै धन्यवाद"))
        assertEquals(MascotMood.CONFUSED, EmotionDetector.detectMood("मैले बुझिन"))
        assertEquals(MascotMood.ERROR, EmotionDetector.detectMood("माफ गर्नुहोस्, भएन"))
    }

    @Test
    fun expressiveKeywords() {
        assertEquals(MascotMood.HAPPY, EmotionDetector.detectMood("That's great, thank you!"))
        assertEquals(MascotMood.ERROR, EmotionDetector.detectMood("Sorry, that failed with an error"))
        assertEquals(MascotMood.CONFUSED, EmotionDetector.detectMood("I don't understand, could you clarify?"))
    }

    @Test
    fun liveStatesWinOverKeywords() {
        assertEquals(
            MascotMood.LISTENING,
            EmotionDetector.detectMood("play music", MascotMood.LISTENING),
        )
        assertEquals(
            MascotMood.THINKING,
            EmotionDetector.detectMood("open youtube", MascotMood.THINKING),
        )
        assertEquals(
            MascotMood.ERROR,
            EmotionDetector.detectMood("great song", MascotMood.ERROR),
        )
    }

    @Test
    fun keywordOutfitWinsWhileSpeaking() {
        assertEquals(
            MascotMood.MUSIC,
            EmotionDetector.detectMood("Playing your song now", MascotMood.SPEAKING),
        )
        assertEquals(
            MascotMood.SPEAKING,
            EmotionDetector.detectMood("Here is the weather for today", MascotMood.SPEAKING),
        )
    }

    @Test
    fun noMatchFallsBackToState() {
        assertEquals(MascotMood.IDLE, EmotionDetector.detectMood("What is the capital of Nepal?"))
        assertEquals(MascotMood.HAPPY, EmotionDetector.detectMood("", MascotMood.HAPPY))
        assertNull(EmotionDetector.keywordMood("   "))
        assertNull(EmotionDetector.keywordMood("Tell me a story about a river"))
    }

    @Test
    fun wholeTokenMatchingAvoidsFalsePositives() {
        // "display" contains "play"-like letters but is not a music request.
        assertNull(EmotionDetector.keywordMood("Fix the display"))
        // "watch" as a noun still counts as video intent only as a token;
        // unrelated words containing keywords must not fire.
        assertNull(EmotionDetector.keywordMood("The locksmithing course starts Monday"))
    }

    @Test
    fun orbEmotionBridge() {
        assertEquals(MascotMood.CONTROLLER, OrbEmotion.ACTING.toMascotMood())
        assertEquals(MascotMood.CONFUSED, OrbEmotion.SAD.toMascotMood())
        assertEquals(
            MascotMood.VIDEO,
            EmotionDetector.detectMood("watch this video", OrbEmotion.SPEAKING),
        )
        assertEquals(
            MascotMood.LISTENING,
            EmotionDetector.detectMood("watch this video", OrbEmotion.LISTENING),
        )
    }
}
