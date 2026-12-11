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
}
