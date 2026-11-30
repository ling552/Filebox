package com.lingling.filebox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownRendererTest {
    @Test
    fun rendersHeadingsListsAndInlineFormatting() {
        val html = StorageOps.markdownToHtml("# Title\n\n- **bold**\n- `code`")
        assertTrue(html.contains("<h1>Title</h1>"))
        assertTrue(html.contains("<li><strong>bold</strong></li>"))
        assertTrue(html.contains("<li><code>code</code></li>"))
    }

    @Test
    fun escapesHtmlBeforeRendering() {
        val html = StorageOps.markdownToHtml("<script>alert(1)</script>")
        assertTrue(html.contains("&lt;script&gt;"))
        assertTrue(!html.contains("<script>alert(1)</script>"))
    }

    @Test
    fun apkOneUsesSystemInstallerMimeType() {
        assertEquals("application/vnd.android.package-archive", StorageOps.mimeType("package.apk.1"))
    }
}
