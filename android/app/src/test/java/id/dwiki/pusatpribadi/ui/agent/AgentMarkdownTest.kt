package id.dwiki.pusatpribadi.ui.agent

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentMarkdownTest {
    @Test
    fun parsesHeadingsBulletsParagraphsAndFencedCode() {
        val md = """
            # Ringkasan
            Paragraf dengan **tebal** dan `kode`.

            - Item satu
            - Item dua

            ```kotlin
            fun main() = println("hi")
            ```
        """.trimIndent()

        val blocks = parseMarkdownBlocks(md)
        assertEquals(5, blocks.size)
        assertEquals(MarkdownBlock.Heading(1, "Ringkasan"), blocks[0])
        assertEquals(MarkdownBlock.Paragraph("Paragraf dengan **tebal** dan `kode`."), blocks[1])
        assertEquals(MarkdownBlock.BulletItem("•", "Item satu"), blocks[2])
        assertEquals(MarkdownBlock.BulletItem("•", "Item dua"), blocks[3])
        assertEquals(MarkdownBlock.CodeBlock("kotlin", """fun main() = println("hi")"""), blocks[4])
    }

    @Test
    fun parsesInlineBoldItalicAndCodeSpans() {
        val out = parseInlineMarkdown("Halo **Teras** `v3` *kalem*", Color.Gray, Color.Red)
        assertEquals("Halo Teras  v3  kalem", out.text)
        assertTrue(out.spanStyles.size >= 3)
    }
}
