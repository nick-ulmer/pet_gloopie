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
        assertTrue("Expected at least 12 placeholder GLB assets in ${dir.path}", glbs.size >= 12)
        for (file in glbs) {
            assertTrue("Invalid GLB header in ${file.name}", GlbHeaderValidator.isValidGlb(file.readBytes()))
        }

        val wavs = dir.listFiles { f -> f.extension == "wav" }.orEmpty()
        assertTrue("Expected 7 placeholder WAV SFX in ${dir.path}", wavs.size >= 7)
        for (wav in wavs) {
            val bytes = wav.readBytes()
            assertTrue("Short WAV header in ${wav.name}", bytes.size > 44)
            assertTrue("Missing RIFF magic in ${wav.name}", String(bytes, 0, 4) == "RIFF")
            assertTrue("Missing WAVE magic in ${wav.name}", String(bytes, 8, 4) == "WAVE")
        }

        val pngs = dir.listFiles { f -> f.extension == "png" }.orEmpty()
        assertTrue("Expected 4 placeholder PNG icons in ${dir.path}", pngs.size >= 4)
        for (png in pngs) {
            val bytes = png.readBytes()
            assertTrue("Invalid PNG signature in ${png.name}", bytes.size > 8 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte())
        }
    }
}
