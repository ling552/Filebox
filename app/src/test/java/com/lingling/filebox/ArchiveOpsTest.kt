package com.lingling.filebox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.InvocationTargetException

class ArchiveOpsTest {
    @Test fun recognisesSupportedArchives() {
        listOf("a.zip", "a.TAR", "a.tar.gz", "a.tgz", "a.7z").forEach { assertTrue(it, ArchiveOps.isArchive(it)) }
        listOf("a.gz", "a.rar", "a.zip.txt", "").forEach { assertFalse(it, ArchiveOps.isArchive(it)) }
    }

    @Test fun rejectsTraversalAndAbsolutePaths() {
        val method = ArchiveOps::class.java.getDeclaredMethod("validateEntryName", String::class.java).apply { isAccessible = true }
        listOf("../evil.txt", "a/../evil", "/absolute", "\\\\server\\x", "C:\\evil", "a/./b", "a/..\\evil", "a\u0000b").forEach { path ->
            val error = try { method.invoke(ArchiveOps, path); null } catch (e: InvocationTargetException) { e.targetException }
            assertTrue("should reject $path", error is SecurityException)
        }
        assertEquals("folder/nested.txt", method.invoke(ArchiveOps, "folder/nested.txt"))
    }
}
