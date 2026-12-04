package com.example.pet_gloopie

import com.example.pet_gloopie.assets.GlbHeaderValidator
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class GlbHeaderValidationTest {

    @Test
    fun rejectsInvalidOrTruncatedGlbBytes() {
        assertFalse(GlbHeaderValidator.isValidGlb(ByteArray(0)))
        assertFalse(GlbHeaderValidator.isValidGlb("not a glb file at all!!".toByteArray()))

        // Valid magic & version, but declared length exceeds actual payload size
        val badLen = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(0x46546C67)
            .putInt(2)
            .putInt(9999)
            .array()
        assertFalse(GlbHeaderValidator.isValidGlb(badLen))
    }

    @Test
    fun validatesBundledPlaceholderGlbFilesWhenPresent() {
        // Check from either project root or module directory depending on Gradle test runner cwd
        val candidateDirs = listOf(
            File("src/main/assets/placeholders"),
            File("app/src/main/assets/placeholders"),
        )
        val dir = candidateDirs.firstOrNull { it.isDirectory } ?: return
        val glbs = dir.listFiles { f -> f.extension == "glb" }.orEmpty()
        assertTrue("Expected placeholder GLB assets in ${dir.path}", glbs.isNotEmpty())
        for (file in glbs) {
            assertTrue("Invalid GLB header in ${file.name}", GlbHeaderValidator.isValidGlb(file.readBytes()))
        }
    }
}
