package com.neko.rewrite.hook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MsgElementExtractorTest {

    private open class FakeTextElement(
        @JvmField var atType: Int = 0,
        @JvmField var content: String? = null
    )

    private class SubTextElement(
        atType: Int = 0,
        content: String? = null
    ) : FakeTextElement(atType = atType, content = content)

    private open class FakeMsgElement(
        @JvmField var elementType: Int,
        @JvmField var textElement: Any? = null
    )

    private class SubMsgElement(
        elementType: Int,
        textElement: Any? = null
    ) : FakeMsgElement(elementType = elementType, textElement = textElement)

    @Test
    fun `mention element with atType 2 is preserved and only body text is extracted`() {
        val mentionText = FakeTextElement(atType = 2, content = "@猫娘")
        val bodyText = FakeTextElement(atType = 0, content = " 晚上吃饭吗")

        val elements = arrayListOf(
            FakeMsgElement(elementType = MsgElementExtractor.KELEMTYPETEXT, textElement = mentionText),
            FakeMsgElement(elementType = MsgElementExtractor.KELEMTYPETEXT, textElement = bodyText)
        )
        val args: Array<Any?> = arrayOf(12345L, "peer", elements)

        val segments = MsgElementExtractor.extractRewritableSegments(args)

        assertEquals(1, segments.size)
        assertEquals(" 晚上吃饭吗", segments[0].content)
        assertTrue(segments[0].textElement === bodyText)

        // Mutating extracted segment leaves @mention untouched
        assertTrue(MsgElementExtractor.writeContent(segments[0].textElement, " 晚上吃饭吗喵~"))
        assertEquals("@猫娘", mentionText.content)
        assertEquals(" 晚上吃饭吗喵~", bodyText.content)
    }

    @Test
    fun `atAll element with atType 1 is also skipped`() {
        val atAllText = FakeTextElement(atType = 1, content = "@全体成员")
        val bodyText = FakeTextElement(atType = 0, content = " 大家注意")

        val elements = listOf(
            FakeMsgElement(elementType = MsgElementExtractor.KELEMTYPETEXT, textElement = atAllText),
            FakeMsgElement(elementType = MsgElementExtractor.KELEMTYPETEXT, textElement = bodyText)
        )

        val segments = MsgElementExtractor.extractRewritableSegments(arrayOf(elements))

        assertEquals(1, segments.size)
        assertEquals(" 大家注意", segments[0].content)
        assertEquals("@全体成员", atAllText.content)
    }

    @Test
    fun `non-text elements and null or blank text elements are ignored`() {
        val imageWithTextPayload = FakeTextElement(atType = 0, content = "should_ignore_image")
        val faceWithTextPayload = FakeTextElement(atType = 0, content = "should_ignore_face")
        val blankText = FakeTextElement(atType = 0, content = "   \t\n ")
        val emptyText = FakeTextElement(atType = 0, content = "")
        val nullContentText = FakeTextElement(atType = 0, content = null)
        val validText = FakeTextElement(atType = 0, content = "正常消息")

        val elements = listOf(
            null,
            FakeMsgElement(elementType = 2, textElement = imageWithTextPayload),
            FakeMsgElement(elementType = 6, textElement = faceWithTextPayload),
            FakeMsgElement(elementType = MsgElementExtractor.KELEMTYPETEXT, textElement = null),
            FakeMsgElement(elementType = MsgElementExtractor.KELEMTYPETEXT, textElement = blankText),
            FakeMsgElement(elementType = MsgElementExtractor.KELEMTYPETEXT, textElement = emptyText),
            FakeMsgElement(elementType = MsgElementExtractor.KELEMTYPETEXT, textElement = nullContentText),
            FakeMsgElement(elementType = MsgElementExtractor.KELEMTYPETEXT, textElement = validText)
        )

        val segments = MsgElementExtractor.extractRewritableSegments(arrayOf(null, "not_a_list", elements))

        assertEquals(1, segments.size)
        assertEquals("正常消息", segments[0].content)
    }

    @Test
    fun `multiple text segments are extracted in order`() {
        val seg1 = FakeTextElement(atType = 0, content = "第一段")
        val mention = FakeTextElement(atType = 2, content = "@小明")
        val seg2 = FakeTextElement(atType = 0, content = " 第二段")
        val seg3 = SubTextElement(atType = 0, content = "第三段")

        val elements = listOf(
            FakeMsgElement(elementType = MsgElementExtractor.KELEMTYPETEXT, textElement = seg1),
            FakeMsgElement(elementType = MsgElementExtractor.KELEMTYPETEXT, textElement = mention),
            FakeMsgElement(elementType = 2, textElement = null),
            SubMsgElement(elementType = MsgElementExtractor.KELEMTYPETEXT, textElement = seg2),
            SubMsgElement(elementType = MsgElementExtractor.KELEMTYPETEXT, textElement = seg3)
        )

        val segments = MsgElementExtractor.extractRewritableSegments(arrayOf(elements))

        assertEquals(listOf("第一段", " 第二段", "第三段"), segments.map { it.content })
    }

    @Test
    fun `empty or null args return empty list and writeContent fails gracefully on invalid target`() {
        assertTrue(MsgElementExtractor.extractRewritableSegments(null).isEmpty())
        assertTrue(MsgElementExtractor.extractRewritableSegments(emptyArray()).isEmpty())
        assertTrue(MsgElementExtractor.extractRewritableSegments(arrayOf(listOf("plain_string"))).isEmpty())
        assertFalse(MsgElementExtractor.writeContent(Any(), "new"))
    }
}
