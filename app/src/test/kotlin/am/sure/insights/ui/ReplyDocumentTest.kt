package am.sure.insights.ui

import androidx.compose.ui.text.AnnotatedString
import org.junit.Assert.*
import org.junit.Test

class ReplyDocumentTest {
    @Test fun richAnswersKeepProseListsAlignmentAndOpaqueCurrencies() {
        val reply = ReplyDocument.parse("""
            ## February spending

            Food **rose** by *less* than $12.30.

            1. First
            2. Second

            | Account | Amount |
            | --- | ---: |
            | Current | £35.10 |
            | Other | ¥5,012 |

            > A note

            ---

            ```
            198.50 CAD
            ```
        """.trimIndent())
        assertEquals(ReplyDocument.Kind.Heading, (reply.blocks.first() as ReplyDocument.Line).kind)
        assertEquals(2, (reply.blocks[1] as ReplyDocument.Line).value.spanStyles.size)
        assertEquals("1. First", reply.blocks[2].spoken)
        val table = reply.blocks.filterIsInstance<ReplyDocument.Table>().single()
        assertEquals(setOf(1), table.trailing)
        assertEquals("Account, Amount\nCurrent, £35.10\nOther, ¥5,012", table.spoken)
        assertTrue(reply.blocks.contains(ReplyDocument.Rule))
        assertTrue(reply.spoken.contains("Food rose by less than $12.30."))
        assertEquals(ReplyDocument.Kind.Code, (reply.blocks.last() as ReplyDocument.Line).kind)
    }

    @Test fun noImageOrLinkTargetEntersTheRenderedMessage() {
        val doc = ReplyDocument.parse("See [details](https://sure.example/private) and ![chart](https://images.example/path).")
        assertEquals("See details and chart.", doc.spoken)
        assertFalse(doc.spoken.contains("https"))
    }

    @Test fun numericWordsAreMaskedAcrossStylesAndScripts() {
        val line = ReplyDocument.parse("The amount **$50**.10 went to *food* on ١٧/٨.").blocks.first() as ReplyDocument.Line
        val masked = line.value.hiddenAmounts()
        assertEquals("The amount •••• went to food on ••••", masked.text)
        assertTrue(masked.spanStyles.isNotEmpty())
        assertEquals("••••", AnnotatedString("€3,500.18").hiddenAmounts().text)
        assertEquals("Total ••••\nSpent ••••\u00a0today",
            AnnotatedString("Total $𝟷𝟶𝟶.𝟻𝟶\nSpent १०\u00a0today").hiddenAmounts().text)
        assertEquals("••••", AnnotatedString("𝟸").hiddenAmounts().text)
    }

    @Test fun unsupportedOrUnusuallyLargeMessagesRemainAvailableAsText() {
        val large = "**bold** ".repeat(4000)
        assertEquals(large, ReplyDocument.parse(large).spoken)
        assertEquals("still here", ReplyDocument.parse("```\nstill here").spoken)
        assertEquals("Unfinished **text", ReplyDocument.parse("Unfinished **text").spoken)
    }

    @Test fun revealFinishesWordsAndDoesNotSplitUtf16Pairs() {
        val text = "First answer 🌲 " + "🌲".repeat(120) + " end"
        val steps = revealSteps(text)
        assertTrue(steps.first() >= "First".length)
        assertEquals(text.length, steps.last())
        assertTrue(steps.zipWithNext().all { (first, second) -> first < second })
        assertTrue(steps.none { text[it - 1].isHighSurrogate() })
        assertTrue(revealSteps("").isEmpty())
    }
}
