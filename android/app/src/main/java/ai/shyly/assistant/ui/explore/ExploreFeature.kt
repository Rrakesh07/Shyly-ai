package ai.shyly.assistant.ui.explore

enum class ExploreFeature(val title: String, val description: String, val inputLabel: String) {
    CODING("Coding assistant", "Explain, debug, improve or format code", "Describe the task and paste code if useful"),
    WRITING("Writing assistant", "Draft, rewrite or polish everyday and professional writing", "Describe what you need or paste a draft"),
    LEARNING("Learning assistant", "Learn concepts with explanations, examples and practice", "What would you like to learn?"),
    SUMMARIZER("Summarizer", "Turn long notes or documents into clear key points", "Paste the text you want summarized"),
    TRANSLATOR("Translator", "Translate naturally while preserving meaning and tone", "Enter the text to translate"),
    GENERAL("General assistant", "Ask SHYLY AI anything", "What can SHYLY AI help with?"),
}

object ExplorePromptBuilder {
    val codingLanguages = listOf("Kotlin", "Java", "Python", "JavaScript", "C++", "HTML/CSS")
    val writingTasks = listOf("Email", "Professional message", "Essay", "Report", "Rewrite", "Grammar correction", "Content generation")
    val learningModes = listOf("Concept explanation", "Step-by-step lesson", "Programming tutorial", "Worked examples", "Practice questions", "Study help")

    fun build(feature: ExploreFeature, input: String, option: String = "", targetLanguage: String = ""): String {
        val task = input.trim()
        if (task.isEmpty()) return ""
        return when (feature) {
            ExploreFeature.CODING -> """Coding assistant — ${option.ifBlank { "General" }}

Help me with this coding request. Explain important assumptions, preserve intended behavior, and include complete fenced code blocks with the correct language when code is useful. Do not claim to execute code.

$task"""
            ExploreFeature.WRITING -> """Writing assistant — ${option.ifBlank { "Writing help" }}

Help me with this writing task. Match the audience and tone I describe, keep the meaning accurate, and provide a polished draft with a brief explanation of substantial edits when useful.

$task"""
            ExploreFeature.LEARNING -> """Learning assistant — ${option.ifBlank { "Concept explanation" }}

Teach this clearly at the level I ask for. Use accurate steps, concrete examples, and practice questions when they fit. Do not pretend that I completed an exercise.

$task"""
            ExploreFeature.SUMMARIZER -> """Summarize the following material. Preserve key facts and caveats, separate the main points from details, and do not add claims that are absent from the source.

$task"""
            ExploreFeature.TRANSLATOR -> """Translate the text below into ${targetLanguage.trim().ifBlank { option.ifBlank { "the requested language" } }}. Preserve the original meaning, register and tone. Return the translation first; mention ambiguity only when it materially affects the translation.

$task"""
            ExploreFeature.GENERAL -> task
        }
    }
}
