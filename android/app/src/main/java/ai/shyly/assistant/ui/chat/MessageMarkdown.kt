package ai.shyly.assistant.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import androidx.compose.ui.unit.em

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
internal fun inlineMarkdown(
    source: String,
    linkColor: Color = Color(0xFF4660F2),
    codeBackground: Color = Color(0x223F6BFF),
): AnnotatedString {
    val token = INLINE_TOKEN_REGEX
    val result = buildAnnotatedString {
        var cursor = 0
        token.findAll(source).forEach { match ->
            append(source.substring(cursor, match.range.first))
            val raw = match.value
            when {
                raw.startsWith("**") && raw.endsWith("**") || raw.startsWith("__") && raw.endsWith("__") ->
                    pushStyle(SpanStyle(fontWeight = FontWeight.Bold)).also { append(raw.substring(2, raw.length - 2)); pop() }
                raw.startsWith('`') -> pushStyle(
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 0.92.em,
                        background = codeBackground,
                    ),
                ).also { append(raw.drop(1).dropLast(1)); pop() }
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
fun MarkdownContent(
    source: String,
    modifier: Modifier = Modifier,
    bodyStyle: TextStyle? = null,
) {
    val blocks = remember(source) { parseMarkdownBlocks(source) }
    val uriHandler = LocalUriHandler.current
    val body = bodyStyle ?: MaterialTheme.typography.bodyMedium
    // Links come from model output: confirm before leaving the app.
    var pendingUrl by remember { mutableStateOf<String?>(null) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        blocks.forEachIndexed { index, block ->
            when (block) {
                is MarkdownBlock.Text -> Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    block.source.lines().forEach { line ->
                        val trimmed = line.trimStart()
                        val headingPrefix = trimmed.takeWhile { it == '#' }.take(6)
                        when {
                            trimmed.isBlank() -> Spacer(Modifier.height(4.dp))
                            trimmed == "---" || trimmed == "***" || trimmed == "___" -> Box(
                                Modifier.fillMaxWidth().padding(vertical = 6.dp).height(1.dp)
                                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                                    .clearAndSetSemantics { },
                            )
                            headingPrefix.isNotEmpty() && trimmed.drop(headingPrefix.length).startsWith(' ') ->
                                MarkdownLine(
                                    text = trimmed.drop(headingPrefix.length).trim(),
                                    style = when (headingPrefix.length) {
                                        1 -> MaterialTheme.typography.titleLarge
                                        2 -> MaterialTheme.typography.titleMedium
                                        else -> MaterialTheme.typography.titleSmall
                                    },
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
                                    onLinkClick = { pendingUrl = it },
                                )
                            trimmed.startsWith("> ") -> Row(
                                Modifier.fillMaxWidth()
                                    .background(
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                        RoundedCornerShape(topEnd = 12.dp, bottomEnd = 12.dp),
                                    )
                                    .padding(end = 12.dp, top = 8.dp, bottom = 8.dp),
                            ) {
                                Box(
                                    Modifier.width(3.dp).fillMaxHeight()
                                        .background(MaterialTheme.colorScheme.tertiary, CircleShape)
                                        .clearAndSetSemantics { },
                                )
                                MarkdownLine(
                                    text = trimmed.drop(2),
                                    style = body.copy(fontStyle = FontStyle.Italic),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 12.dp),
                                    onLinkClick = { pendingUrl = it },
                                )
                            }
                            trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("+ ") -> Row(
                                Modifier.padding(start = 2.dp),
                            ) {
                                Box(
                                    Modifier.padding(top = 8.dp).size(6.dp)
                                        .background(MaterialTheme.colorScheme.primary, CircleShape)
                                        .clearAndSetSemantics { },
                                )
                                MarkdownLine(
                                    text = trimmed.drop(2),
                                    style = body,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f).padding(start = 10.dp),
                                    onLinkClick = { pendingUrl = it },
                                )
                            }
                            NUMBERED_ITEM_REGEX.containsMatchIn(trimmed) -> Row(
                                Modifier.padding(start = 2.dp),
                            ) {
                                val prefix = trimmed.substringBefore(' ')
                                Text(
                                    prefix,
                                    style = body.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                MarkdownLine(
                                    text = trimmed.substringAfter(' '),
                                    style = body,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f).padding(start = 8.dp),
                                    onLinkClick = { pendingUrl = it },
                                )
                            }
                            else -> MarkdownLine(
                                text = line,
                                style = body,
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
    val codeBackground = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
    // Parsing is remembered per line instead of re-running on every
    // recomposition (streaming deltas recompose the whole bubble).
    val annotated = remember(text, linkColor, codeBackground) {
        inlineMarkdown(text, linkColor, codeBackground)
    }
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
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        shadowElevation = 2.dp,
    ) {
        Column {
            // Header strip: language left, copy right.
            Row(
                Modifier.fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                    .padding(start = 14.dp, end = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.clearAndSetSemantics { }) {
                        listOf(
                            MaterialTheme.colorScheme.tertiary,
                            MaterialTheme.colorScheme.primary,
                            MaterialTheme.colorScheme.secondary,
                        ).forEach { dot ->
                            Box(Modifier.size(7.dp).background(dot.copy(alpha = 0.75f), CircleShape))
                        }
                    }
                    Text(
                        language.ifBlank { "Code" }.uppercase(),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                TextButton(
                    onClick = { clipboard.setText(AnnotatedString(code)); copied = true },
                    modifier = Modifier.heightIn(min = 48.dp)
                        .semantics(mergeDescendants = true) { contentDescription = "Copy code" },
                ) {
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
            val lineCount = remember(code) { code.count { it == '\n' } + 1 }
            SelectionContainer {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                ) {
                    if (lineCount > 1) {
                        Text(
                            (1..lineCount).joinToString("\n"),
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier.clearAndSetSemantics { },
                        )
                        Spacer(Modifier.width(12.dp))
                    }
                    Text(
                        text = highlighted,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
fun CopyResponseButton(response: String) {
    val clipboard = LocalClipboardManager.current
    var copied by remember(response) { mutableStateOf(false) }
    Surface(
        onClick = { clipboard.setText(AnnotatedString(response)); copied = true },
        modifier = Modifier.heightIn(min = 48.dp)
            .semantics(mergeDescendants = true) { contentDescription = "Copy response" },
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            CopyGlyph(MaterialTheme.colorScheme.primary)
            Text(
                if (copied) "Copied" else "Copy",
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

@Composable
private fun CopyGlyph(color: Color) {
    Canvas(Modifier.size(16.dp).clearAndSetSemantics { }) {
        val stroke = Stroke(width = size.minDimension * 0.10f)
        // Two overlapping sheets.
        drawRoundRect(
            color = color,
            topLeft = Offset(size.width * 0.34f, size.height * 0.10f),
            size = Size(size.width * 0.56f, size.height * 0.62f),
            cornerRadius = CornerRadius(size.minDimension * 0.12f),
            style = stroke,
        )
        drawRoundRect(
            color = color,
            topLeft = Offset(size.width * 0.10f, size.height * 0.28f),
            size = Size(size.width * 0.56f, size.height * 0.62f),
            cornerRadius = CornerRadius(size.minDimension * 0.12f),
            style = stroke,
        )
    }
}
