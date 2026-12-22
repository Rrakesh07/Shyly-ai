package ai.shyly.assistant.ui.chat

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.text.ClickableText
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp

internal sealed interface MarkdownBlock {
    data class Text(val source: String) : MarkdownBlock
    data class Code(val language: String, val source: String) : MarkdownBlock
}

internal fun parseMarkdownBlocks(source: String): List<MarkdownBlock> {
    val blocks = mutableListOf<MarkdownBlock>()
    val prose = StringBuilder()
    var code: StringBuilder? = null
    var language = ""
    source.lines().forEach { line ->
        if (line.trimStart().startsWith("```")) {
            val active = code
            if (active == null) {
                if (prose.isNotEmpty()) blocks += MarkdownBlock.Text(prose.toString().trimEnd()).also { prose.clear() }
                language = line.trim().removePrefix("```").trim().take(24)
                code = StringBuilder()
            } else {
                blocks += MarkdownBlock.Code(language, active.toString().trimEnd())
                code = null
                language = ""
            }
        } else if (code != null) {
            if (code!!.isNotEmpty()) code!!.append('\n')
            code!!.append(line)
        } else {
            if (prose.isNotEmpty()) prose.append('\n')
            prose.append(line)
        }
    }
    code?.let { blocks += MarkdownBlock.Code(language, it.toString()) }
    if (prose.isNotEmpty()) blocks += MarkdownBlock.Text(prose.toString())
    return blocks
}

private val INLINE_TOKEN_REGEX =
    Regex("""\*\*.+?\*\*|__.+?__|`[^`]+`|\*[^*\n]+\*|_[^_\n]+_|\[([^\]]+)\]\((https?://[^)]+)\)""")
private val NUMBERED_ITEM_REGEX = Regex("^[0-9]+\\. ")

/**
 * [linkColor] comes from the theme at render time so links keep contrast
 * in both light and dark schemes; the default is the light-theme primary.
 */
internal fun inlineMarkdown(source: String, linkColor: Color = Color(0xFF4660F2)): AnnotatedString {
    val token = INLINE_TOKEN_REGEX
    val result = buildAnnotatedString {
        var cursor = 0
        token.findAll(source).forEach { match ->
            append(source.substring(cursor, match.range.first))
            val raw = match.value
            when {
                raw.startsWith("**") && raw.endsWith("**") || raw.startsWith("__") && raw.endsWith("__") ->
                    pushStyle(SpanStyle(fontWeight = FontWeight.Bold)).also { append(raw.substring(2, raw.length - 2)); pop() }
                raw.startsWith('`') -> pushStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = Color(0x223F6BFF))).also { append(raw.drop(1).dropLast(1)); pop() }
                raw.startsWith('*') && raw.endsWith('*') || raw.startsWith('_') && raw.endsWith('_') ->
                    pushStyle(SpanStyle(fontStyle = FontStyle.Italic)).also { append(raw.substring(1, raw.length - 1)); pop() }
                raw.startsWith('[') -> {
                    val label = raw.substringAfter('[').substringBefore(']')
                    val url = raw.substringAfter("](").removeSuffix(")")
                    pushStringAnnotation("URL", url)
                    pushStyle(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline))
                    append(label)
                    pop(); pop()
                }
            }
            cursor = match.range.last + 1
        }
        append(source.substring(cursor))
    }
    return result
}

internal fun syntaxHighlightedCode(
    language: String,
    code: String,
    keywordColor: Color,
    stringColor: Color,
    commentColor: Color,
    numberColor: Color,
    tagColor: Color,
): AnnotatedString {
    val lang = language.lowercase()
    val html = lang.contains("html") || lang.contains("xml")
    val keywords = when {
        lang.contains("python") -> "and|as|assert|async|await|break|class|continue|def|del|elif|else|except|False|finally|for|from|global|if|import|in|is|lambda|None|nonlocal|not|or|pass|raise|return|True|try|while|with|yield"
        lang.contains("kotlin") -> "as|break|by|class|companion|const|constructor|continue|data|do|else|enum|false|for|fun|if|import|in|interface|is|lateinit|object|open|override|package|private|protected|public|return|sealed|suspend|this|throw|true|try|val|var|when|while"
        lang.contains("java") -> "abstract|boolean|break|byte|case|catch|char|class|const|continue|default|do|double|else|enum|extends|final|finally|float|for|if|implements|import|instanceof|int|interface|long|new|null|package|private|protected|public|return|short|static|super|switch|this|throw|throws|try|void|volatile|while|true|false"
        lang.contains("javascript") || lang == "js" || lang == "jsx" || lang == "typescript" -> "async|await|break|case|catch|class|const|continue|debugger|default|delete|do|else|export|extends|false|finally|for|from|function|if|import|in|instanceof|let|new|null|of|return|static|super|switch|this|throw|true|try|typeof|var|void|while|yield"
        lang.contains("c++") || lang == "cpp" || lang == "c" -> "auto|bool|break|case|catch|char|class|const|continue|default|delete|do|double|else|enum|false|float|for|if|int|long|namespace|new|nullptr|private|protected|public|return|short|signed|sizeof|static|std|struct|switch|template|this|throw|true|try|typedef|typename|unsigned|using|virtual|void|while"
        else -> ""
    }
    val tokenRegex = buildString {
        append("(?<comment><!--[\\s\\S]*?-->|//[^\\n]*|/\\*[\\s\\S]*?\\*/")
        if (lang.contains("python") || lang.contains("shell") || lang.contains("yaml")) append("|#[^\\n]*")
        append(")|(?<string>\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'")
        if (lang.contains("javascript") || lang == "js" || lang == "jsx" || lang.contains("typescript")) append("|`(?:\\\\.|[^`\\\\])*`")
        if (html) append(")|(?<tag></?[A-Za-z][^>]*>)") else append(")")
        append("|(?<number>\\b(?:0[xX][0-9A-Fa-f]+|\\d+(?:\\.\\d+)?)\\b)")
        if (keywords.isNotEmpty()) append("|(?<keyword>\\b(?:$keywords)\\b)")
    }
    val tokens = Regex(tokenRegex)
    return androidx.compose.ui.text.buildAnnotatedString {
        var cursor = 0
        tokens.findAll(code).forEach { match ->
            append(code.substring(cursor, match.range.first))
            val raw = match.value
            val color = when {
                match.groups["comment"] != null -> commentColor
                match.groups["string"] != null -> stringColor
                html && match.groups["tag"] != null -> tagColor
                match.groups["number"] != null -> numberColor
                else -> keywordColor
            }
            pushStyle(SpanStyle(color = color))
            append(raw)
            pop()
            cursor = match.range.last + 1
        }
        append(code.substring(cursor))
    }
}

@Composable
fun MarkdownContent(source: String, modifier: Modifier = Modifier) {
    val blocks = remember(source) { parseMarkdownBlocks(source) }
    val uriHandler = LocalUriHandler.current
    // Links come from model output: confirm before leaving the app.
    var pendingUrl by remember { mutableStateOf<String?>(null) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(9.dp)) {
        blocks.forEachIndexed { index, block ->
            when (block) {
                is MarkdownBlock.Text -> Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    block.source.lines().forEach { line ->
                        val trimmed = line.trimStart()
                        val headingPrefix = trimmed.takeWhile { it == '#' }.take(6)
                        when {
                            headingPrefix.isNotEmpty() && trimmed.drop(headingPrefix.length).startsWith(' ') ->
                                MarkdownLine(
                                    text = trimmed.drop(headingPrefix.length).trim(),
                                    style = if (headingPrefix.length <= 2) {
                                        MaterialTheme.typography.titleMedium
                                    } else {
                                        MaterialTheme.typography.titleSmall
                                    },
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(vertical = 3.dp),
                                    onLinkClick = { pendingUrl = it },
                                )
                            trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("+ ") -> Row {
                                Text("•  ", color = MaterialTheme.colorScheme.primary)
                                MarkdownLine(
                                    text = trimmed.drop(2),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    onLinkClick = { pendingUrl = it },
                                )
                            }
                            NUMBERED_ITEM_REGEX.containsMatchIn(trimmed) -> Row {
                                val prefix = trimmed.substringBefore(' ')
                                Text("$prefix  ", color = MaterialTheme.colorScheme.primary)
                                MarkdownLine(
                                    text = trimmed.substringAfter(' '),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    onLinkClick = { pendingUrl = it },
                                )
                            }
                            else -> MarkdownLine(
                                text = line,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.fillMaxWidth(),
                                onLinkClick = { pendingUrl = it },
                            )
                        }
                    }
                }
                is MarkdownBlock.Code -> CodeBlock(block.language, block.source, key = index)
            }
        }
    }
    pendingUrl?.let { url ->
        AlertDialog(
            onDismissRequest = { pendingUrl = null },
            title = { Text("Open this link?") },
            text = { Text(url, style = MaterialTheme.typography.bodyMedium) },
            confirmButton = {
                TextButton(onClick = {
                    pendingUrl = null
                    runCatching { uriHandler.openUri(url) }
                }) { Text("Open") }
            },
            dismissButton = {
                TextButton(onClick = { pendingUrl = null }) { Text("Cancel") }
            },
        )
    }
}

@Suppress("DEPRECATION") // ClickableText: link offsets need the annotated-string API.
@Composable
private fun MarkdownLine(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    onLinkClick: (String) -> Unit,
) {
    val linkColor = MaterialTheme.colorScheme.primary
    // Parsing is remembered per line instead of re-running on every
    // recomposition (streaming deltas recompose the whole bubble).
    val annotated = remember(text, linkColor) { inlineMarkdown(text, linkColor) }
    ClickableText(
        text = annotated,
        modifier = modifier,
        style = style.copy(color = color),
        onClick = { offset ->
            annotated.getStringAnnotations("URL", offset, offset)
                .firstOrNull()?.let { onLinkClick(it.item) }
        },
    )
}

@Composable
private fun CodeBlock(language: String, code: String, key: Int) {
    val clipboard = LocalClipboardManager.current
    var copied by remember(key, code) { mutableStateOf(false) }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
        shape = MaterialTheme.shapes.medium,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
    ) {
        Column {
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(language.ifBlank { "Code" }, Modifier.padding(top = 11.dp), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { clipboard.setText(AnnotatedString(code)); copied = true }) {
                    Text(if (copied) "Copied" else "Copy code")
                }
            }
            val keywordColor = MaterialTheme.colorScheme.primary
            val stringColor = MaterialTheme.colorScheme.tertiary
            val commentColor = MaterialTheme.colorScheme.onSurfaceVariant
            val numberColor = MaterialTheme.colorScheme.secondary
            val highlighted = remember(language, code, keywordColor, stringColor, commentColor, numberColor) {
                syntaxHighlightedCode(
                    language = language,
                    code = code,
                    keywordColor = keywordColor,
                    stringColor = stringColor,
                    commentColor = commentColor,
                    numberColor = numberColor,
                    tagColor = keywordColor,
                )
            }
            Text(
                text = highlighted,
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 13.dp),
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
fun CopyResponseButton(response: String) {
    val clipboard = LocalClipboardManager.current
    var copied by remember(response) { mutableStateOf(false) }
    TextButton(onClick = { clipboard.setText(AnnotatedString(response)); copied = true }) {
        Text(if (copied) "Copied" else "Copy response")
    }
}
