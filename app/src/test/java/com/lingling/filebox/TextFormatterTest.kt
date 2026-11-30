package com.lingling.filebox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextFormatterTest {
    @Test
    fun formatsJson() {
        val result = TextFormatter.formatJson("{\"name\":\"Filebox\",\"items\":[1,2]}")
        assertEquals(
            "{\n  \"name\": \"Filebox\",\n  \"items\": [\n    1,\n    2\n  ]\n}",
            result.text
        )
    }

    @Test
    fun preservesXmlMixedContentWhitespace() {
        val result = TextFormatter.formatXml("<p>Hello <b>x</b> world</p>")
        assertTrue(result.isSuccess)
        assertTrue(result.text!!.contains("<p>Hello <b>x</b> world</p>"))
    }

    @Test
    fun preservesXmlSpaceAndDocumentNodes() {
        val result = TextFormatter.formatXml(
            "<?pi before?><root><!--top--><a xml:space=\"preserve\">  x  </a></root><!--after--><?pi done?>"
        )
        assertTrue(result.isSuccess)
        val text = result.text!!
        assertTrue(text.contains("<?pi before?>"))
        assertTrue(text.contains("<!--top-->"))
        assertTrue(text.contains("<a xml:space=\"preserve\">  x  </a>"))
        assertTrue(text.contains("<!--after-->"))
        assertTrue(text.contains("<?pi done?>"))
    }

    @Test
    fun rejectsDoctype() {
        val result = TextFormatter.formatXml("<!DOCTYPE root [<!ENTITY x \"bad\">]><root>&x;</root>")
        assertFalse(result.isSuccess)
        assertTrue(result.error!!.contains("DOCTYPE"))
    }
}
