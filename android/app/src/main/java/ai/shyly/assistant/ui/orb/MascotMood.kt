package ai.shyly.assistant.ui.orb

import ai.shyly.assistant.assistant.OrbEmotion

/** Expressive moods of the SHYLY cat-blob mascot. Outfit moods dress her up. */
enum class MascotMood {
    IDLE, LISTENING, THINKING, SPEAKING, HAPPY,
    MUSIC, VIDEO, CONTROLLER, SECURITY, SLEEPY, ERROR, CONFUSED,
}

/** Home-screen emotion → mascot mood. SAD shows as concerned ERROR-soft. */
internal fun OrbEmotion.toMascotMood(): MascotMood = when (this) {
    OrbEmotion.IDLE -> MascotMood.IDLE
    OrbEmotion.LISTENING -> MascotMood.LISTENING
    OrbEmotion.THINKING, OrbEmotion.ACTING -> MascotMood.THINKING
    OrbEmotion.SPEAKING -> MascotMood.SPEAKING
    OrbEmotion.HAPPY -> MascotMood.HAPPY
    OrbEmotion.SAD -> MascotMood.ERROR
    OrbEmotion.CONFUSED -> MascotMood.CONFUSED
    OrbEmotion.ERROR -> MascotMood.ERROR
}
