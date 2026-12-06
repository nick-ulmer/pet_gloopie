package com.example.pet_gloopie

import com.example.pet_gloopie.animation.PoseAndGlbParser
import com.example.pet_gloopie.capture.AnimatedWebpEncoder
import com.example.pet_gloopie.model.CaptureResolutionPreset
import com.example.pet_gloopie.model.CustomPoseEntry
import com.example.pet_gloopie.model.PalEyeExpression
import com.example.pet_gloopie.model.PoseSourceCategory
import com.example.pet_gloopie.model.TentacleCurlPreset
import com.example.pet_gloopie.render.FilamentLightingHelper
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PoseAndWebpTest {

    @Test
    fun animatedWebpMuxerWritesValidRiffVp8xAnimAndAnmfChunks() {
        // Minimal valid single-frame RIFF WEBP payload containing one VP8L lossless chunk
        val sampleVp8lPayload = byteArrayOf(0x2F, 0x00, 0x00, 0x00, 0x10) // 5 bytes (odd length to test padding)
        val singleFrame = ByteBuffer.allocate(12 + 8 + 6).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(4 + 8 + 6)
            put("WEBP".toByteArray())
            put("VP8L".toByteArray())
            putInt(sampleVp8lPayload.size)
            put(sampleVp8lPayload)
            put(0) // pad byte
        }.array()

        val out = ByteArrayOutputStream()
        AnimatedWebpEncoder.writeAnimatedWebpFromFrameBytes(
            width = 320,
            height = 480,
            singleFrameWebpPayloads = listOf(singleFrame to 50, singleFrame to 50),
            output = out,
            loopCount = 0,
        )
        val result = out.toByteArray()
        assertEquals("RIFF", String(result, 0, 4))
        assertEquals("WEBP", String(result, 8, 4))
        assertEquals("VP8X", String(result, 12, 4))
        val vp8xFlags = ByteBuffer.wrap(result, 20, 4).order(ByteOrder.LITTLE_ENDIAN).int
        assertEquals(0x12, vp8xFlags) // Alpha + Animation bits set
        assertEquals("ANIM", String(result, 30, 4))
        assertEquals("ANMF", String(result, 44, 4))
    }

    @Test
    fun tentacleCurlPresetsAndPoseJsonRoundTripWorkCleanly() {
        val swirl = PoseAndGlbParser.buildTentaclePresetRotations(TentacleCurlPreset.CURLY_SWIRL)
        assertTrue(swirl.containsKey("legA_01"))
        assertTrue(swirl.containsKey("legB_08_l"))
        assertTrue(PoseAndGlbParser.buildTentaclePresetRotations(TentacleCurlPreset.RESET).isEmpty())

        val pose = CustomPoseEntry(
            id = "pose_test_01",
            name = "Happy Curtsy",
            category = PoseSourceCategory.CUSTOM_IN_APP,
            boneRotationsDeg = mapOf("head" to floatArrayOf(12f, -18f, 4f)),
            eyeExpression = PalEyeExpression.HAPPY,
        )
        val json = PoseAndGlbParser.serializePoseToJson(pose)
        val decoded = PoseAndGlbParser.deserializePoseFromJson(json)
        assertNotNull(decoded)
        assertEquals("Happy Curtsy", decoded!!.name)
        assertEquals(PalEyeExpression.HAPPY, decoded.eyeExpression)
        assertArrayEquals(floatArrayOf(12f, -18f, 4f), decoded.boneRotationsDeg["head"], 0.001f)
    }

    @Test
    fun capturesDimensionsPreserveAspectAndAlignTo16() {
        val (w1080, h1080) = FilamentLightingHelper.computeCaptureDimensions(
            aspectRatio = 9f / 16f,
            preset = CaptureResolutionPreset.FHD_1080,
        )
        assertEquals(0, w1080 % 16)
        assertEquals(0, h1080 % 16)
        assertTrue(w1080 >= 1088)
        assertTrue(h1080 >= 1920)

        val (wSq, hSq) = FilamentLightingHelper.computeCaptureDimensions(
            aspectRatio = 1.0f,
            preset = CaptureResolutionPreset.UHD_2160,
        )
        assertEquals(wSq, hSq)
        assertEquals(2160, wSq)
    }

    @Test
    fun parsesRealGloopieGlbAnimationChannelsWhenPresent() {
        val glbFile = listOf(
            File("src/main/assets/pals/gloopie/gloopie.glb"),
            File("app/src/main/assets/pals/gloopie/gloopie.glb"),
        ).firstOrNull { it.isFile } ?: return
        val anims = PoseAndGlbParser.parseCustomAnimationsFromBytes(glbFile.readBytes(), "gloopie")
        assertTrue(anims.isNotEmpty())
        assertTrue(anims.first().tracksByBoneName.isNotEmpty())
    }
}
