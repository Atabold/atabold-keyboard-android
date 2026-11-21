package org.futo.inputmethod.latin.kbfr

import org.futo.inputmethod.latin.utils.ZipFileHelper
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ZipFileHelperTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun archive(vararg entries: Pair<String, ByteArray>): File {
        val file = temp.newFile("dictionary.zip")
        ZipOutputStream(file.outputStream()).use { zip ->
            for ((name, bytes) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return file
    }

    @Test
    fun extractsNestedFilesAndEmptyDirectories() {
        val contents = byteArrayOf(0, 42, -1)
        val file = archive("empty/" to byteArrayOf(), "build/data/table.bin" to contents)
        val shared = temp.root.resolve("shared")

        ZipFileHelper.extract(file, shared)

        assertTrue(shared.resolve("empty").isDirectory)
        assertArrayEquals(contents, shared.resolve("build/data/table.bin").readBytes())
    }

    @Test
    fun acceptsAnEntryForTheExistingRoot() {
        val shared = temp.newFolder("shared")
        val file = archive("./" to byteArrayOf(), "default.yaml" to "config_version: 1".toByteArray())

        ZipFileHelper.extract(file, shared)

        assertEquals("config_version: 1", shared.resolve("default.yaml").readText())
    }

    @Test
    fun validationRejectsASiblingWithTheSameNamePrefix() {
        val shared = temp.newFolder("shared").canonicalFile
        val neighbor = temp.newFolder("shared-backup").canonicalFile
        val marker = neighbor.resolve("marker")
        marker.writeText("original")

        assertThrows(SecurityException::class.java) {
            ZipFileHelper.checkedExtractionTarget(shared, marker.relativeTo(shared).path)
        }

        assertEquals("original", marker.readText())
        assertEquals(listOf("marker"), neighbor.listFiles()!!.map { it.name })
    }
}
