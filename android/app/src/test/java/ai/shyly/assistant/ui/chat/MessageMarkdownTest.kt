package ai.shyly.assistant.ui.chat

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.*
import org.junit.Test

class MessageMarkdownTest {
    @Test fun splitsCodeFenceFromMarkdownAndKeepsLanguage() {
        val blocks = parseMarkdownBlocks("Use **this**:\n```kotlin\nval answer = 42\n```")
        assertEquals(2, blocks.size)
        assertTrue(blocks[0] is MarkdownBlock.Text)
        assertEquals(MarkdownBlock.Code("kotlin", "val answer = 42"), blocks[1])
    }

    @Test fun inlineMarkdownAddsStrongCodeAndLinkStyles() {
        val result = inlineMarkdown("**bold** `code` [docs](https://example.com)")
        assertEquals("bold code docs", result.text)
        assertTrue(result.spanStyles.any { it.item.fontWeight == FontWeight.Bold })
        assertTrue(result.spanStyles.any { it.item.fontFamily == FontFamily.Monospace })
        assertEquals("https://example.com", result.getStringAnnotations("URL", 0, result.length).single().item)
    }

    @Test fun syntaxHighlighterKeepsCodeAndAddsLanguageTokenStyles() {
        val source = "fun answer() = 42 // useful"
        val highlighted = syntaxHighlightedCode(
            "kotlin", source,
            keywordColor = androidx.compose.ui.graphics.Color.Blue,
            stringColor = androidx.compose.ui.graphics.Color.Green,
            commentColor = androidx.compose.ui.graphics.Color.Gray,
            numberColor = androidx.compose.ui.graphics.Color.Red,
            tagColor = androidx.compose.ui.graphics.Color.Magenta,
        )
        assertEquals(source, highlighted.text)
        assertTrue(highlighted.spanStyles.any { it.item.color == androidx.compose.ui.graphics.Color.Blue })
        assertTrue(highlighted.spanStyles.any { it.item.color == androidx.compose.ui.graphics.Color.Red })
        assertTrue(highlighted.spanStyles.any { it.item.color == androidx.compose.ui.graphics.Color.Gray })
    }

    @Test fun htmlTagsUseTagHighlighting() {
        val highlighted = syntaxHighlightedCode(
            "html", "<strong>Hi</strong>",
            keywordColor = androidx.compose.ui.graphics.Color.Blue,
            stringColor = androidx.compose.ui.graphics.Color.Green,
            commentColor = androidx.compose.ui.graphics.Color.Gray,
            numberColor = androidx.compose.ui.graphics.Color.Red,
            tagColor = androidx.compose.ui.graphics.Color.Magenta,
        )
        assertEquals("<strong>Hi</strong>", highlighted.text)
        assertEquals(2, highlighted.spanStyles.count { it.item.color == androidx.compose.ui.graphics.Color.Magenta })
    }

    @Test fun inlineCodeUsesSuppliedThemeBackground() {
        val background = androidx.compose.ui.graphics.Color.Magenta
        val result = inlineMarkdown("run `main()` now", codeBackground = background)
        assertEquals("run main() now", result.text)
        assertTrue(result.spanStyles.any { it.item.background == background })
    }
}
