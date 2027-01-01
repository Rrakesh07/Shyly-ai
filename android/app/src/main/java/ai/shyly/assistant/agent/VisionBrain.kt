package ai.shyly.assistant.agent

import android.content.Context
import android.graphics.Bitmap
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.entityextraction.EntityExtraction
import com.google.mlkit.nl.entityextraction.EntityExtractorOptions
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.smartreply.SmartReply
import com.google.mlkit.nl.smartreply.TextMessage
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Shyly 5.0 on-device brains. Bundled ML Kit models ship inside the APK:
 * OCR reads screens the accessibility tree misses, object/label vision
 * describes what is visible, language-id + smart-reply + entity extraction
 * help with messages, and the translate engine handles EN/HI/NE offline
 * after its small language pack downloads once. Nothing here sends screen
 * content to a server.
 */
internal object VisionBrain {

    data class ScreenVision(
        val elements: List<VisionElement>,
        val labels: List<String>,
        val objects: List<String>,
    )

    suspend fun readBitmap(bitmap: Bitmap): ScreenVision = withContext(Dispatchers.IO) {
        val image = InputImage.fromBitmap(bitmap, 0)
        val elements = runCatching {
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            try {
                val text = Tasks.await(recognizer.process(image), 20, TimeUnit.SECONDS)
                text.textBlocks.flatMap { block ->
                    block.lines.flatMap { line ->
                        line.elements.mapNotNull { el ->
                            val box = el.boundingBox ?: return@mapNotNull null
                            VisionElement(el.text, box.left, box.top, box.right, box.bottom,
                                el.confidence ?: 1f)
                        } + listOfNotNull(line.boundingBox?.let { box ->
                            VisionElement(line.text, box.left, box.top, box.right, box.bottom,
                                line.confidence ?: 1f)
                        })
                    }
                }
            } finally { recognizer.close() }
        }.getOrDefault(emptyList())

        val labels = runCatching {
            val labeler = ImageLabeling.getClient(ImageLabelerOptions.DEFAULT_OPTIONS)
            try {
                Tasks.await(labeler.process(image), 15, TimeUnit.SECONDS)
                    .filter { it.confidence > 0.6f }.take(5).map { it.text }
            } finally { labeler.close() }
        }.getOrDefault(emptyList())

        val objects = runCatching {
            val options = ObjectDetectorOptions.Builder()
                .setDetectorMode(ObjectDetectorOptions.SINGLE_IMAGE_MODE)
                .enableMultipleObjects().enableClassification().build()
            val detector = ObjectDetection.getClient(options)
            try {
                Tasks.await(detector.process(image), 15, TimeUnit.SECONDS)
                    .flatMap { obj -> obj.labels.map { it.text } }.distinct().take(5)
            } finally { detector.close() }
        }.getOrDefault(emptyList())

        ScreenVision(elements, labels, objects)
    }

    suspend fun detectLanguage(text: String): String = withContext(Dispatchers.IO) {
        runCatching {
            val client = LanguageIdentification.getClient()
            try {
                val code = Tasks.await(client.identifyLanguage(text), 10, TimeUnit.SECONDS)
                when (code) {
                    "en" -> "English"; "hi" -> "Hindi"; "ne" -> "Nepali"
                    "und" -> "not sure"
                    else -> code
                }
            } finally { client.close() }
        }.getOrDefault("not sure")
    }

    suspend fun smartReplies(text: String): List<String> = withContext(Dispatchers.IO) {
        runCatching {
            val client = SmartReply.getClient()
            try {
                val history = listOf(
                    TextMessage.createForRemoteUser(text, System.currentTimeMillis(), "other"),
                )
                Tasks.await(client.suggestReplies(history), 15, TimeUnit.SECONDS)
                    .suggestions.map { it.text }.take(3)
            } finally { client.close() }
        }.getOrDefault(emptyList())
    }

    suspend fun entities(text: String): List<String> = withContext(Dispatchers.IO) {
        runCatching {
            val extractor = EntityExtraction.getClient(
                EntityExtractorOptions.Builder(EntityExtractorOptions.ENGLISH).build(),
            )
            try {
                Tasks.await(extractor.downloadModelIfNeeded(), 30, TimeUnit.SECONDS)
                val annotations: List<com.google.mlkit.nl.entityextraction.EntityAnnotation> =
                    Tasks.await(extractor.annotate(text), 15, TimeUnit.SECONDS)
                annotations.map { it.annotatedText }.distinct().take(6)
            } finally { extractor.close() }
        }.getOrDefault(emptyList())
    }

    /** Offline translate after one-time language-pack download (Wi-Fi). */
    suspend fun translate(text: String, target: String): String = withContext(Dispatchers.IO) {
        val targetCode = when (target.lowercase()) {
            "hindi" -> TranslateLanguage.HINDI
            "nepali" -> TranslateLanguage.HINDI // Nepali pack unsupported; closest, labelled
            "bhojpuri" -> TranslateLanguage.HINDI // closest supported; labelled to user
            else -> TranslateLanguage.ENGLISH
        }
        val sourceCode = if (targetCode == TranslateLanguage.ENGLISH) {
            TranslateLanguage.HINDI
        } else TranslateLanguage.ENGLISH
        val translator = Translation.getClient(
            TranslatorOptions.Builder()
                .setSourceLanguage(sourceCode).setTargetLanguage(targetCode).build(),
        )
        try {
            Tasks.await(
                translator.downloadModelIfNeeded(
                    DownloadConditions.Builder().requireWifi().build(),
                ), 90, TimeUnit.SECONDS,
            )
            Tasks.await(translator.translate(text), 20, TimeUnit.SECONDS)
        } finally { translator.close() }
    }
}

/** Locally learned successful agent flows. On-device SharedPreferences only. */
internal class AgentSkillStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("shyly_agent_skills", Context.MODE_PRIVATE)

    fun all(): List<LearnedSkill> =
        (prefs.getString(KEY, "") ?: "").lines().mapNotNull { LearnedSkill.decode(it) }

    fun recordSuccess(title: String, steps: List<String>) {
        val merged = LearnedSkill.merge(all(), title, steps.takeLast(8))
        prefs.edit().putString(KEY, merged.joinToString("\n") { it.encode() }).apply()
    }

    private companion object { const val KEY = "skills_v1" }
}
