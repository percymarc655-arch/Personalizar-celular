package com.cleanx.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicTest {
    private val now = 1_000 * DAY_MS

    private fun item(path: String, size: Long = 20_000, age: Int = 0) = FileItem(
        key = "/s/$path", name = path.substringAfterLast('/'), size = size,
        modified = now - age * DAY_MS, relativePath = path, source = Source.FILE, uri = path
    )

    private fun opener(content: Map<String, ByteArray>) = Opener { content[it.uri]?.inputStream() }

    @Test
    fun detectsOnlyIdenticalContent() {
        val a = ByteArray(200_000) { 1 }
        val differentAtEnd = a.copyOf().also { it[199_999] = 2 }
        val files = listOf(item("a", 200_000, 5), item("b", 200_000, 1), item("c", 200_000))
        val groups = findDuplicates(files, opener(mapOf("a" to a, "b" to a.copyOf(), "c" to differentAtEnd)))
        assertEquals(1, groups.size)
        assertEquals(listOf("a", "b"), groups[0].files.map { it.name })
        assertEquals("a", groups[0].keeper.name)
        assertEquals(200_000L, groups[0].wasted)
    }

    @Test
    fun sameFileFromTwoSourcesIsNotADuplicate() {
        val files = listOf(item("a"), item("a").copy(source = Source.DOCUMENT, uri = "x"))
        val bytes = ByteArray(20_000)
        assertTrue(findDuplicates(files, opener(mapOf("a" to bytes, "x" to bytes))).isEmpty())
    }

    @Test
    fun unreadableOrShortFilesAreIgnored() {
        val files = listOf(item("a"), item("b"))
        assertTrue(findDuplicates(files, opener(emptyMap())).isEmpty())
        val short = ByteArray(10)
        assertTrue(findDuplicates(files, opener(mapOf("a" to short, "b" to short))).isEmpty())
    }

    @Test
    fun neverSelectsEveryCopy() {
        val group = DuplicateGroup(listOf(item("a", age = 3), item("b")))
        val safe = protectOneCopy(group.files.map { it.key }.toSet(), listOf(group))
        assertEquals(setOf("/s/b"), safe)
    }

    @Test
    fun junkKeepsOneCopyEvenWhenAllAreOldDownloads() {
        val group = DuplicateGroup(listOf(item("Download/a", age = 200), item("Download/b", age = 100)))
        val junk = junkFiles(group.files, listOf(group), now)
        assertEquals(listOf("b"), junk.map { it.name })
    }

    @Test
    fun temporaryAndOldDownloadRules() {
        assertTrue(isTemporary(item("x/file.tmp", age = 2), now))
        assertFalse(isTemporary(item("Download/video.part"), now))
        assertTrue(isTemporary(item("DCIM/.thumbnails/1.jpg"), now))
        assertFalse(isTemporary(item("Documents/notes.log", age = 500), now))
        assertTrue(isOldDownload(item("Download/x.apk", age = 91), now))
        assertFalse(isOldDownload(item("Documents/x.pdf", age = 500), now))
    }

    @Test
    fun categoriesDoNotOverlap() {
        assertEquals(Category.DOWNLOAD, categoryOf(item("Download/a.jpg")))
        assertEquals(Category.IMAGE, categoryOf(item("DCIM/a.JPG")))
        assertEquals(Category.DOCUMENT, categoryOf(item("Documents/a.pdf")))
    }

    @Test
    fun unusedApps() {
        assertTrue(isUnused(null, now - 60 * DAY_MS, now))
        assertFalse(isUnused(null, now - DAY_MS, now))
        assertFalse(isUnused(now - DAY_MS, 0, now))
        assertTrue(isUnused(now - 31 * DAY_MS, 0, now))
    }

    @Test
    fun formatsSizes() {
        assertEquals("999 B", formatBytes(999))
        assertEquals("1.5 KB", formatBytes(1_500))
        assertEquals("1.0 MB", formatBytes(999_999))
        assertEquals("64.0 GB", formatBytes(64_000_000_000))
    }
}
