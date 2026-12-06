package com.example.pet_gloopie.capture

import android.graphics.Bitmap
import android.os.Build
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure-Kotlin RIFF Extended Animated WebP (`VP8X` + `ANIM` + `ANMF`) muxer.
 *
 * Android's built-in `Bitmap.compress(WEBP*)` encodes individual WebP frames complete with
 * lossless/lossy alpha chunks (`ALPH` + `VP8 ` or `VP8L`). This muxer strips the outer single-frame
 * RIFF wrapper and combines those native Skia/libwebp chunks into a spec-compliant animated WebP
 * with full alpha transparency (`0x00000000` background clear + dispose-to-background per frame).
 */
object AnimatedWebpEncoder {

    private const val VP8X_FLAG_ALPHA = 0x10
    private const val VP8X_FLAG_ANIMATION = 0x02

    /** Disposal = 1 (clear previous frame to transparent background), Blending = 0 (alpha blend). */
    private const val ANMF_FLAGS_DISPOSE_ALPHA = 0x01

    /**
     * Streams already-encoded single-frame WebP byte payloads into [output].
     * Kept decoupled from `android.graphics.Bitmap` here so JVM tests can verify exact RIFF output.
     */
    fun writeAnimatedWebpFromFrameBytes(
        width: Int,
        height: Int,
        singleFrameWebpPayloads: List<Pair<ByteArray, Int>>, // (singleFrameWebpFileBytes, durationMs)
        output: OutputStream,
        loopCount: Int = 0,
    ) {
        require(width > 0 && height > 0) { "WebP dimensions must be positive." }
        require(singleFrameWebpPayloads.isNotEmpty()) { "At least one WebP frame is required." }

        val anmfChunks = ArrayList<ByteArray>(singleFrameWebpPayloads.size)
        for ((singleWebpBytes, durationMs) in singleFrameWebpPayloads) {
            val payloadChunks = extractImageSubChunks(singleWebpBytes)
            if (payloadChunks.isEmpty()) continue
            anmfChunks.add(
                buildAnmfChunk(
                    width = width,
                    height = height,
                    durationMs = durationMs.coerceIn(10, 60_000),
                    subChunksBytes = payloadChunks,
                )
            )
        }
        require(anmfChunks.isNotEmpty()) { "No valid WebP image sub-chunks found in frames." }

        val vp8xChunk = buildVp8xChunk(width = width, height = height)
        val animChunk = buildAnimChunk(loopCount = loopCount)

        val riffPayloadSize = 4L + vp8xChunk.size + animChunk.size + anmfChunks.sumOf { it.size.toLong() }
        val header = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).apply {
            put('R'.code.toByte()); put('I'.code.toByte()); put('F'.code.toByte()); put('F'.code.toByte())
            putInt(riffPayloadSize.toInt())
            put('W'.code.toByte()); put('E'.code.toByte()); put('B'.code.toByte()); put('P'.code.toByte())
        }.array()

        output.write(header)
        output.write(vp8xChunk)
        output.write(animChunk)
        for (chunk in anmfChunks) {
            output.write(chunk)
        }
        output.flush()
    }

    /**
     * Encodes one Android `ARGB_8888` bitmap (un-premultiplied or standard) into single-frame WebP bytes.
     */
    @Suppress("DEPRECATION")
    fun compressBitmapToSingleWebp(bitmap: Bitmap, quality: Int = 86): ByteArray {
        val baos = ByteArrayOutputStream(bitmap.width * bitmap.height / 2)
        val fmt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (quality >= 100) Bitmap.CompressFormat.WEBP_LOSSLESS else Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            Bitmap.CompressFormat.WEBP
        }
        bitmap.compress(fmt, quality.coerceIn(10, 100), baos)
        return baos.toByteArray()
    }

    /**
     * Extracts raw `(ALPH + VP8 )` or `(VP8L)` sub-chunks from a single-frame `RIFF....WEBP` byte array.
     */
    internal fun extractImageSubChunks(webpBytes: ByteArray): ByteArray {
        if (webpBytes.size < 20) return ByteArray(0)
        if (webpBytes[0] != 'R'.code.toByte() || webpBytes[8] != 'W'.code.toByte()) return ByteArray(0)
        val bb = ByteBuffer.wrap(webpBytes).order(ByteOrder.LITTLE_ENDIAN)
        bb.position(12)
        val out = ByteArrayOutputStream(webpBytes.size)
        while (bb.remaining() >= 8) {
            val fcc = ByteArray(4).also { bb.get(it) }.decodeToString()
            val size = bb.int
            if (size < 0 || size > bb.remaining()) break
            val paddedSize = size + (size and 1)
            val payload = ByteArray(size).also { bb.get(it) }
            if ((size and 1) == 1 && bb.remaining() >= 1) {
                bb.get()
            }
            if (fcc == "ALPH" || fcc == "VP8 " || fcc == "VP8L") {
                val hdr = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).apply {
                    put(fcc.toByteArray(Charsets.US_ASCII))
                    putInt(size)
                }.array()
                out.write(hdr)
                out.write(payload)
                if ((paddedSize and 1) == 0 && (size and 1) == 1) {
                    out.write(0)
                }
            }
        }
        return out.toByteArray()
    }

    private fun buildVp8xChunk(width: Int, height: Int): ByteArray {
        val bb = ByteBuffer.allocate(18).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("VP8X".toByteArray(Charsets.US_ASCII))
        bb.putInt(10)
        bb.putInt(VP8X_FLAG_ALPHA or VP8X_FLAG_ANIMATION)
        putUint24Le(bb, width - 1)
        putUint24Le(bb, height - 1)
        return bb.array()
    }

    private fun buildAnimChunk(loopCount: Int): ByteArray {
        val bb = ByteBuffer.allocate(14).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("ANIM".toByteArray(Charsets.US_ASCII))
        bb.putInt(6)
        bb.putInt(0x00000000) // Transparent BGRA background
        bb.putShort(loopCount.coerceIn(0, 65535).toShort())
        return bb.array()
    }

    private fun buildAnmfChunk(
        width: Int,
        height: Int,
        durationMs: Int,
        subChunksBytes: ByteArray,
    ): ByteArray {
        val payloadSize = 16 + subChunksBytes.size
        val oddPad = payloadSize and 1
        val bb = ByteBuffer.allocate(8 + payloadSize + oddPad).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("ANMF".toByteArray(Charsets.US_ASCII))
        bb.putInt(payloadSize)
        putUint24Le(bb, 0) // frameX / 2
        putUint24Le(bb, 0) // frameY / 2
        putUint24Le(bb, width - 1)
        putUint24Le(bb, height - 1)
        putUint24Le(bb, durationMs)
        bb.put(ANMF_FLAGS_DISPOSE_ALPHA.toByte())
        bb.put(subChunksBytes)
        if (oddPad == 1) bb.put(0)
        return bb.array()
    }

    private fun putUint24Le(bb: ByteBuffer, value: Int) {
        bb.put((value and 0xFF).toByte())
        bb.put(((value ushr 8) and 0xFF).toByte())
        bb.put(((value ushr 16) and 0xFF).toByte())
    }
}
