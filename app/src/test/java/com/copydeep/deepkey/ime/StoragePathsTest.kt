package com.copydeep.deepkey.ime

import java.io.File
import java.io.IOException
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StoragePathsTest {

    @Test
    fun deleteFileAndTempRemovesBothMainAndTempFiles() {
        val dir = Files.createTempDirectory("deepkey-storage-test").toFile()
        try {
            val main = File(dir, "history.tsv").apply { writeText("data") }
            val temp = StoragePaths.tempFileFor(main).apply { writeText("partial") }
            assertTrue(main.exists())
            assertTrue(temp.exists())

            assertTrue(StoragePaths.deleteFileAndTemp(main))
            assertFalse(main.exists())
            assertFalse(temp.exists())
            // Calling again when already absent stays idempotent.
            assertTrue(StoragePaths.deleteFileAndTemp(main))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun directorySizeBytesSumsNestedFilesAndHandlesMissingPath() {
        val dir = Files.createTempDirectory("deepkey-size-test").toFile()
        try {
            val sub = File(dir, "nested").apply { mkdirs() }
            File(dir, "a.bin").writeBytes(ByteArray(12))
            File(sub, "b.bin").writeBytes(ByteArray(28))

            assertEquals(40L, StoragePaths.directorySizeBytes(dir))
            assertEquals(0L, StoragePaths.directorySizeBytes(File(dir, "does-not-exist")))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun writeAtomicallyCreatesParentsReplacesTargetAndCleansUpTempOnFailure() {
        val dir = Files.createTempDirectory("deepkey-atomic-test").toFile()
        try {
            val target = File(File(dir, "nested"), "history.tsv")
            assertTrue(
                StoragePaths.writeAtomically(target) { writer ->
                    writer.appendLine("v1")
                    writer.appendLine("hello")
                },
            )
            assertEquals("v1\nhello\n", target.readText().replace("\r\n", "\n"))
            assertFalse(StoragePaths.tempFileFor(target).exists())

            assertFalse(
                StoragePaths.writeAtomically(target) { writer ->
                    writer.appendLine("partial")
                    throw IOException("simulated disk failure")
                },
            )
            assertEquals("v1\nhello\n", target.readText().replace("\r\n", "\n"))
            assertFalse(StoragePaths.tempFileFor(target).exists())
        } finally {
            dir.deleteRecursively()
        }
    }
}
