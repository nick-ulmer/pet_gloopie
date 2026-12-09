package com.example.pet_gloopie.animation

import android.opengl.Matrix
import com.example.pet_gloopie.model.CustomAnimationEntry
import com.example.pet_gloopie.model.CustomPoseEntry
import com.example.pet_gloopie.model.PalEyeExpression
import com.example.pet_gloopie.model.PoseBoneGroup
import com.example.pet_gloopie.model.PoseSourceCategory
import com.example.pet_gloopie.model.TentacleCurlPreset
import com.google.android.filament.Engine
import com.google.android.filament.gltfio.FilamentAsset
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-Kotlin binary glTF 2.0 (`.glb`) pose/animation parser, JSON pose serializer,
 * Tentacle Curl preset generator, and runtime Filament skeletal bone-matrix applier.
 *
 * Keeps custom user poses & Blender animation exports cleanly decoupled from native Palworld `.glb`
 * clips while allowing retargeting by bone name onto both Gloopie and Gloopie Primo.
 */
object PoseAndGlbParser {

    data class ParsedKeyframe(
        val timeSec: Float,
        val quaternion: FloatArray, // x, y, z, w
    )

    data class ParsedBoneTrack(
        val boneName: String,
        val times: FloatArray,
        val quats: Array<FloatArray>,
    ) {
        fun sampleQuaternion(tSec: Float): FloatArray {
            if (times.isEmpty() || quats.isEmpty()) return floatArrayOf(0f, 0f, 0f, 1f)
            if (times.size == 1 || tSec <= times.first()) return quats.first()
            if (tSec >= times.last()) return quats.last()

            var hi = 1
            while (hi < times.size - 1 && times[hi] < tSec) hi++
            val lo = (hi - 1).coerceAtLeast(0)
            val span = (times[hi] - times[lo]).coerceAtLeast(1e-5f)
            val alpha = ((tSec - times[lo]) / span).coerceIn(0f, 1f)
            return slerpQuat(quats[lo], quats[hi], alpha)
        }
    }

    data class ParsedGlbAnimation(
        val name: String,
        val durationSec: Float,
        val tracksByBoneName: Map<String, ParsedBoneTrack>,
    )

    /**
     * Parses a `.glb` byte buffer into its parsed JSON root map and binary BIN chunk.
     */
    @Suppress("UNCHECKED_CAST")
    internal fun parseGlbChunks(bytes: ByteArray): Pair<Map<String, Any?>, ByteArray>? {
        if (bytes.size < 28) return null
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val magic = bb.int
        val version = bb.int
        val totalLen = bb.int
        if (magic != 0x46546C67 || version != 2 || totalLen > bytes.size) return null

        val jsonLen = bb.int
        val jsonType = bb.int
        if (jsonType != 0x4E4F534A || jsonLen <= 0 || 20 + jsonLen > bytes.size) return null
        val jsonStr = String(bytes, 20, jsonLen, Charsets.UTF_8)
        val json = runCatching { MiniJsonParser(jsonStr).parse() as? Map<String, Any?> }.getOrNull() ?: return null

        val binOffset = 20 + jsonLen
        val binChunk = if (binOffset + 8 <= bytes.size) {
            val binLen = ByteBuffer.wrap(bytes, binOffset, 4).order(ByteOrder.LITTLE_ENDIAN).int
            val binType = ByteBuffer.wrap(bytes, binOffset + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
            if (binType == 0x004E4942 && binOffset + 8 + binLen <= bytes.size) {
                bytes.copyOfRange(binOffset + 8, binOffset + 8 + binLen)
            } else {
                ByteArray(0)
            }
        } else {
            ByteArray(0)
        }
        return json to binChunk
    }

    /**
     * Extracts a static pose from a Blender `.glb` (prefers `animations[0]` at frame 0 when present,
     * falling back to node local rotations). Stored as 4-float local quaternions `[qx, qy, qz, qw]`.
     */
    @Suppress("UNCHECKED_CAST")
    fun parseStaticPoseFromGlb(
        bytes: ByteArray,
        id: String,
        name: String,
        category: PoseSourceCategory = PoseSourceCategory.CUSTOM_BLENDER,
    ): Result<CustomPoseEntry> = runCatching {
        val (json, _) = parseGlbChunks(bytes)
            ?: throw IllegalArgumentException("File is not a valid GLB 2.0 binary.")
        val nodes = json["nodes"] as? List<Any?> ?: emptyList()
        val boneMap = linkedMapOf<String, FloatArray>()

        // Capture node rest/posed local rotations first
        val skipNames = setOf("root", "armature", "scene", "sk_octopusgirl_lod0_skeleton")
        for (rawNode in nodes) {
            val n = rawNode as? Map<String, Any?> ?: continue
            val boneName = (n["name"] as? String)?.trim().orEmpty()
            if (boneName.isEmpty() || boneName.lowercase() in skipNames) continue
            val rotArr = n["rotation"] as? List<Any?>
            if (rotArr != null && rotArr.size == 4) {
                boneMap[boneName] = floatArrayOf(
                    (rotArr[0] as? Number)?.toFloat() ?: 0f,
                    (rotArr[1] as? Number)?.toFloat() ?: 0f,
                    (rotArr[2] as? Number)?.toFloat() ?: 0f,
                    (rotArr[3] as? Number)?.toFloat() ?: 1f,
                )
            }
        }

        // Overlay frame-0 animation channels if animations exist
        val anims = parseCustomAnimationsFromBytes(bytes, idPrefix = id)
        val firstAnim = anims.firstOrNull()
        if (firstAnim != null) {
            for ((bone, track) in firstAnim.tracksByBoneName) {
                if (bone.lowercase() !in skipNames) {
                    boneMap[bone] = track.sampleQuaternion(0f)
                }
            }
        }

        require(boneMap.isNotEmpty()) { "No named bone rotations found inside pose GLB." }
        CustomPoseEntry(
            id = id,
            name = name,
            category = category,
            boneRotationsDeg = boneMap,
            eyeExpression = null,
        )
    }

    /**
     * Extracts all skeletal rotation animation tracks from a custom Blender `.glb`.
     */
    @Suppress("UNCHECKED_CAST")
    fun parseCustomAnimationsFromBytes(
        bytes: ByteArray,
        idPrefix: String,
    ): List<ParsedGlbAnimation> {
        val (json, bin) = parseGlbChunks(bytes) ?: return emptyList()
        val nodes = json["nodes"] as? List<Any?> ?: return emptyList()
        val anims = json["animations"] as? List<Any?> ?: return emptyList()
        val accessors = json["accessors"] as? List<Any?> ?: return emptyList()
        val bufferViews = json["bufferViews"] as? List<Any?> ?: return emptyList()
        if (bin.isEmpty()) return emptyList()

        val result = mutableListOf<ParsedGlbAnimation>()
        for ((aIdx, rawAnim) in anims.withIndex()) {
            val animObj = rawAnim as? Map<String, Any?> ?: continue
            val animName = (animObj["name"] as? String)?.ifBlank { null } ?: "${idPrefix}_Anim_${aIdx + 1}"
            val samplers = animObj["samplers"] as? List<Any?> ?: continue
            val channels = animObj["channels"] as? List<Any?> ?: continue

            val tracks = linkedMapOf<String, ParsedBoneTrack>()
            var maxDur = 0f

            for (rawCh in channels) {
                val ch = rawCh as? Map<String, Any?> ?: continue
                val target = ch["target"] as? Map<String, Any?> ?: continue
                val path = target["path"] as? String ?: ""
                if (path != "rotation") continue
                val nodeIdx = (target["node"] as? Number)?.toInt() ?: -1
                val nodeObj = nodes.getOrNull(nodeIdx) as? Map<String, Any?>
                val boneName = (nodeObj?.get("name") as? String)?.trim().orEmpty()
                if (boneName.isEmpty()) continue

                val samplerIdx = (ch["sampler"] as? Number)?.toInt() ?: -1
                val sampler = samplers.getOrNull(samplerIdx) as? Map<String, Any?> ?: continue
                val inAccIdx = (sampler["input"] as? Number)?.toInt() ?: -1
                val outAccIdx = (sampler["output"] as? Number)?.toInt() ?: -1
                if (inAccIdx < 0 || outAccIdx < 0) continue

                val times = readScalarFloatAccessor(accessors, bufferViews, bin, inAccIdx) ?: continue
                val quats = readQuatVec4Accessor(accessors, bufferViews, bin, outAccIdx) ?: continue
                val count = minOf(times.size, quats.size)
                if (count == 0) continue

                val trimmedTimes = if (times.size == count) times else times.copyOf(count)
                val trimmedQuats = if (quats.size == count) quats else Array(count) { i -> quats[i] }
                maxDur = maxOf(maxDur, trimmedTimes.last())
                tracks[boneName] = ParsedBoneTrack(boneName, trimmedTimes, trimmedQuats)
            }

            if (tracks.isNotEmpty()) {
                result.add(
                    ParsedGlbAnimation(
                        name = animName,
                        durationSec = maxDur.coerceAtLeast(0.1f),
                        tracksByBoneName = tracks,
                    )
                )
            }
        }
        return result
    }

    fun toCustomAnimationEntries(
        parsed: List<ParsedGlbAnimation>,
        sourceLabel: String,
        assetPath: String?,
        localFilePath: String?,
    ): List<CustomAnimationEntry> {
        return parsed.mapIndexed { idx, anim ->
            CustomAnimationEntry(
                id = "custom_${sourceLabel}_${idx}_${anim.name}",
                name = anim.name,
                durationSeconds = anim.durationSec,
                boneCount = anim.tracksByBoneName.size,
                assetPath = assetPath,
                localFilePath = localFilePath,
            )
        }
    }

    fun serializePoseToJson(pose: CustomPoseEntry): String {
        fun esc(s: String): String = s.replace("\\", "\\\\").replace("\"", "\\\"")
        val sb = StringBuilder()
        sb.append("{\n")
        sb.append("  \"id\": \"").append(esc(pose.id)).append("\",\n")
        sb.append("  \"name\": \"").append(esc(pose.name)).append("\",\n")
        sb.append("  \"category\": \"").append(pose.category.name).append("\",\n")
        pose.eyeExpression?.let {
            sb.append("  \"eyeExpression\": \"").append(it.name).append("\",\n")
        }
        sb.append("  \"timestampEpochMs\": ").append(pose.timestampEpochMs).append(",\n")
        sb.append("  \"bones\": {\n")
        val entries = pose.boneRotationsDeg.entries.toList()
        entries.forEachIndexed { idx, (bone, vals) ->
            sb.append("    \"").append(esc(bone)).append("\": [")
            sb.append(vals.joinToString(", ") { it.toString() })
            sb.append("]")
            if (idx < entries.lastIndex) sb.append(",")
            sb.append("\n")
        }
        sb.append("  }\n")
        sb.append("}")
        return sb.toString()
    }

    @Suppress("UNCHECKED_CAST")
    fun deserializePoseFromJson(jsonText: String): CustomPoseEntry? {
        return runCatching {
            val root = MiniJsonParser(jsonText).parse() as? Map<String, Any?> ?: return null
            val id = root["id"] as? String ?: return null
            val name = root["name"] as? String ?: return null
            val catStr = root["category"] as? String ?: PoseSourceCategory.CUSTOM_IN_APP.name
            val category = runCatching { PoseSourceCategory.valueOf(catStr) }.getOrDefault(PoseSourceCategory.CUSTOM_IN_APP)
            val eyeName = root["eyeExpression"] as? String
            val eyeExpr = if (!eyeName.isNullOrEmpty()) runCatching { PalEyeExpression.valueOf(eyeName) }.getOrNull() else null
            val ts = (root["timestampEpochMs"] as? Number)?.toLong() ?: System.currentTimeMillis()
            val bonesObj = root["bones"] as? Map<String, Any?> ?: emptyMap()
            val boneMap = linkedMapOf<String, FloatArray>()
            for ((bone, rawArr) in bonesObj) {
                val arr = rawArr as? List<Any?> ?: continue
                val vals = FloatArray(arr.size) { i -> (arr[i] as? Number)?.toFloat() ?: 0f }
                if (vals.size == 3 || vals.size == 4) {
                    boneMap[bone] = vals
                }
            }
            CustomPoseEntry(
                id = id,
                name = name,
                category = category,
                boneRotationsDeg = boneMap,
                eyeExpression = eyeExpr,
                timestampEpochMs = ts,
            )
        }.getOrNull()
    }

    /**
     * Generates smooth procedural tentacle & body Euler rotations for 1-tap [TentacleCurlPreset]s
     * matching Gloopie's 8-segment tentacles (`legA`, `legB_l/r`, `legC_l/r`, `legD`) and arms.
     */
    fun buildTentaclePresetRotations(preset: TentacleCurlPreset): Map<String, FloatArray> {
        if (preset == TentacleCurlPreset.RESET) return emptyMap()
        val out = linkedMapOf<String, FloatArray>()

        fun applyChain(
            names: List<String>,
            pitchTotalDeg: Float,
            yawTotalDeg: Float,
            rollTotalDeg: Float,
            biasRoot: Float = 0f,
        ) {
            val n = names.size.coerceAtLeast(1)
            names.forEachIndexed { idx, bone ->
                val weight = if (idx == 0) (1f / n) + biasRoot else (1f - biasRoot) / (n - 1).coerceAtLeast(1)
                val p = pitchTotalDeg * weight
                val y = yawTotalDeg * weight
                val r = rollTotalDeg * weight
                if (abs(p) > 0.05f || abs(y) > 0.05f || abs(r) > 0.05f) {
                    out[bone] = floatArrayOf(p, y, r)
                }
            }
        }

        val legA = PoseBoneGroup.TENTACLE_A.boneNames
        val legBL = PoseBoneGroup.TENTACLE_B_L.boneNames
        val legBR = PoseBoneGroup.TENTACLE_B_R.boneNames
        val legCL = PoseBoneGroup.TENTACLE_C_L.boneNames
        val legCR = PoseBoneGroup.TENTACLE_C_R.boneNames
        val legD = PoseBoneGroup.TENTACLE_D.boneNames

        when (preset) {
            TentacleCurlPreset.RELAXED_SPLAY -> {
                applyChain(legA, pitchTotalDeg = 28f, yawTotalDeg = 0f, rollTotalDeg = 0f, biasRoot = 0.2f)
                applyChain(legBL, pitchTotalDeg = 12f, yawTotalDeg = 18f, rollTotalDeg = 22f, biasRoot = 0.15f)
                applyChain(legBR, pitchTotalDeg = 12f, yawTotalDeg = -18f, rollTotalDeg = -22f, biasRoot = 0.15f)
                applyChain(legCL, pitchTotalDeg = -18f, yawTotalDeg = -14f, rollTotalDeg = 18f, biasRoot = 0.15f)
                applyChain(legCR, pitchTotalDeg = -18f, yawTotalDeg = 14f, rollTotalDeg = -18f, biasRoot = 0.15f)
                applyChain(legD, pitchTotalDeg = -32f, yawTotalDeg = 0f, rollTotalDeg = 0f, biasRoot = 0.2f)
            }
            TentacleCurlPreset.CURLY_SWIRL -> {
                applyChain(legA, pitchTotalDeg = 85f, yawTotalDeg = 35f, rollTotalDeg = 18f)
                applyChain(legBL, pitchTotalDeg = 60f, yawTotalDeg = 42f, rollTotalDeg = -35f)
                applyChain(legBR, pitchTotalDeg = 60f, yawTotalDeg = -42f, rollTotalDeg = 35f)
                applyChain(legCL, pitchTotalDeg = -55f, yawTotalDeg = 35f, rollTotalDeg = -25f)
                applyChain(legCR, pitchTotalDeg = -55f, yawTotalDeg = -35f, rollTotalDeg = 25f)
                applyChain(legD, pitchTotalDeg = -75f, yawTotalDeg = -28f, rollTotalDeg = 16f)
            }
            TentacleCurlPreset.TIPPY_TOE -> {
                applyChain(legA, pitchTotalDeg = -35f, yawTotalDeg = 0f, rollTotalDeg = 0f, biasRoot = 0.3f)
                applyChain(legBL, pitchTotalDeg = -22f, yawTotalDeg = 0f, rollTotalDeg = -28f, biasRoot = 0.25f)
                applyChain(legBR, pitchTotalDeg = -22f, yawTotalDeg = 0f, rollTotalDeg = 28f, biasRoot = 0.25f)
                applyChain(legCL, pitchTotalDeg = 20f, yawTotalDeg = 0f, rollTotalDeg = -24f, biasRoot = 0.25f)
                applyChain(legCR, pitchTotalDeg = 20f, yawTotalDeg = 0f, rollTotalDeg = 24f, biasRoot = 0.25f)
                applyChain(legD, pitchTotalDeg = 32f, yawTotalDeg = 0f, rollTotalDeg = 0f, biasRoot = 0.3f)
            }
            TentacleCurlPreset.SWIM_FLUTTER -> {
                out["spine_01"] = floatArrayOf(18f, 0f, 0f)
                out["head"] = floatArrayOf(-14f, 6f, 0f)
                out["upperarm_l"] = floatArrayOf(22f, 20f, -35f)
                out["upperarm_r"] = floatArrayOf(22f, -20f, 35f)
                applyChain(legA, pitchTotalDeg = -64f, yawTotalDeg = 12f, rollTotalDeg = 0f)
                applyChain(legBL, pitchTotalDeg = -48f, yawTotalDeg = 18f, rollTotalDeg = 16f)
                applyChain(legBR, pitchTotalDeg = -58f, yawTotalDeg = -18f, rollTotalDeg = -16f)
                applyChain(legCL, pitchTotalDeg = -70f, yawTotalDeg = -12f, rollTotalDeg = 12f)
                applyChain(legCR, pitchTotalDeg = -62f, yawTotalDeg = 12f, rollTotalDeg = -12f)
                applyChain(legD, pitchTotalDeg = -80f, yawTotalDeg = -15f, rollTotalDeg = 0f)
            }
            TentacleCurlPreset.CUDDLE_CURL -> {
                out["head"] = floatArrayOf(10f, 12f, -8f)
                out["upperarm_l"] = floatArrayOf(35f, -32f, 20f)
                out["lowerarm_l"] = floatArrayOf(25f, -38f, 12f)
                out["upperarm_r"] = floatArrayOf(35f, 32f, -20f)
                out["lowerarm_r"] = floatArrayOf(25f, 38f, -12f)
                applyChain(legA, pitchTotalDeg = 68f, yawTotalDeg = 0f, rollTotalDeg = 0f)
                applyChain(legBL, pitchTotalDeg = 42f, yawTotalDeg = -22f, rollTotalDeg = -45f)
                applyChain(legBR, pitchTotalDeg = 42f, yawTotalDeg = 22f, rollTotalDeg = 45f)
                applyChain(legCL, pitchTotalDeg = -32f, yawTotalDeg = 22f, rollTotalDeg = -42f)
                applyChain(legCR, pitchTotalDeg = -32f, yawTotalDeg = -22f, rollTotalDeg = 42f)
                applyChain(legD, pitchTotalDeg = -60f, yawTotalDeg = 0f, rollTotalDeg = 0f)
            }
            TentacleCurlPreset.STARFISH -> {
                out["upperarm_l"] = floatArrayOf(0f, 0f, -55f)
                out["upperarm_r"] = floatArrayOf(0f, 0f, 55f)
                applyChain(legA, pitchTotalDeg = 45f, yawTotalDeg = 0f, rollTotalDeg = 0f, biasRoot = 0.55f)
                applyChain(legBL, pitchTotalDeg = 16f, yawTotalDeg = 0f, rollTotalDeg = 52f, biasRoot = 0.55f)
                applyChain(legBR, pitchTotalDeg = 16f, yawTotalDeg = 0f, rollTotalDeg = -52f, biasRoot = 0.55f)
                applyChain(legCL, pitchTotalDeg = -24f, yawTotalDeg = 0f, rollTotalDeg = 48f, biasRoot = 0.55f)
                applyChain(legCR, pitchTotalDeg = -24f, yawTotalDeg = 0f, rollTotalDeg = -48f, biasRoot = 0.55f)
                applyChain(legD, pitchTotalDeg = -48f, yawTotalDeg = 0f, rollTotalDeg = 0f, biasRoot = 0.55f)
            }
            TentacleCurlPreset.RESET -> Unit
        }
        return out
    }

    /**
     * Applies [boneOverrides] (either 3-float `[pitchDeg, yawDeg, rollDeg]` in character-local space
     * or 4-float `[qx, qy, qz, qw]` direct local quaternion) plus optional live head look-at directly
     * onto [asset]'s Filament `TransformManager` entities BEFORE calling `animator.updateBoneMatrices()`.
     */
    private val boneOverrideScratch by lazy { BoneOverrideScratch() }

    private class BoneOverrideScratch {
        val rootWorld = FloatArray(16)
        val invRootWorld = FloatArray(16)
        val parentWorld = FloatArray(16)
        val parentRel = FloatArray(16)
        val invParentRel = FloatArray(16)
        val rotChar = FloatArray(16)
        val temp = FloatArray(16)
        val localRotMat = FloatArray(16)
        val localMat = FloatArray(16)
        val headNeckNeck = FloatArray(3)
        val headNeckHead = FloatArray(3)
        val lookMap = LinkedHashMap<String, FloatArray>(4)
    }

    fun applyBoneOverrides(
        engine: Engine,
        asset: FilamentAsset,
        boneOverrides: Map<String, FloatArray>,
        headLookYawDeg: Float = 0f,
        headLookPitchDeg: Float = 0f,
    ) {
        if (boneOverrides.isEmpty() && abs(headLookYawDeg) < 0.1f && abs(headLookPitchDeg) < 0.1f) {
            return
        }
        val tm = engine.transformManager
        val s = boneOverrideScratch
        val rootInst = tm.getInstance(asset.root)
        if (rootInst == 0) return
        tm.getWorldTransform(rootInst, s.rootWorld)
        if (!Matrix.invertM(s.invRootWorld, 0, s.rootWorld, 0)) return

        val effectiveMap = if (abs(headLookYawDeg) > 0.1f || abs(headLookPitchDeg) > 0.1f) {
            s.lookMap.clear()
            for ((k, v) in boneOverrides) s.lookMap[k] = v
            if (!s.lookMap.containsKey("neck") && !s.lookMap.containsKey("head")) {
                s.headNeckNeck[0] = headLookPitchDeg * 0.42f
                s.headNeckNeck[1] = headLookYawDeg * 0.42f
                s.headNeckNeck[2] = 0f
                s.headNeckHead[0] = headLookPitchDeg * 0.58f
                s.headNeckHead[1] = headLookYawDeg * 0.58f
                s.headNeckHead[2] = 0f
                s.lookMap["neck"] = s.headNeckNeck
                s.lookMap["head"] = s.headNeckHead
            }
            s.lookMap
        } else {
            boneOverrides
        }

        val rootWorld = s.rootWorld
        val invRootWorld = s.invRootWorld
        val parentWorld = s.parentWorld
        val parentRel = s.parentRel
        val invParentRel = s.invParentRel
        val rotChar = s.rotChar
        val temp = s.temp
        val localRotMat = s.localRotMat
        val localMat = s.localMat

        for ((boneName, params) in effectiveMap) {
            val entity = asset.getFirstEntityByName(boneName)
            if (entity == 0) continue
            val inst = tm.getInstance(entity)
            if (inst == 0) continue
            tm.getTransform(inst, localMat)

            if (params.size == 4) {
                // Direct local quaternion override [qx, qy, qz, qw] from Blender .glb pose/anim,
                // preserving target Pal bone translation and scale lengths cleanly!
                val scaleX = hypot(localMat[0], hypot(localMat[1], localMat[2])).coerceAtLeast(1e-4f)
                val scaleY = hypot(localMat[4], hypot(localMat[5], localMat[6])).coerceAtLeast(1e-4f)
                val scaleZ = hypot(localMat[8], hypot(localMat[9], localMat[10])).coerceAtLeast(1e-4f)
                quatToMatrix(params[0], params[1], params[2], params[3], localRotMat)
                localRotMat[0] *= scaleX; localRotMat[1] *= scaleX; localRotMat[2] *= scaleX
                localRotMat[4] *= scaleY; localRotMat[5] *= scaleY; localRotMat[6] *= scaleY
                localRotMat[8] *= scaleZ; localRotMat[9] *= scaleZ; localRotMat[10] *= scaleZ
                localRotMat[12] = localMat[12]
                localRotMat[13] = localMat[13]
                localRotMat[14] = localMat[14]
                localRotMat[15] = localMat[15]
                tm.setTransform(inst, localRotMat)
            } else if (params.size == 3) {
                val pDeg = params[0]
                val yDeg = params[1]
                val rDeg = params[2]
                if (abs(pDeg) < 0.01f && abs(yDeg) < 0.01f && abs(rDeg) < 0.01f) continue

                val parentEnt = tm.getParent(inst)
                val parentInst = if (parentEnt != 0) tm.getInstance(parentEnt) else 0
                if (parentInst != 0) {
                    tm.getWorldTransform(parentInst, parentWorld)
                    Matrix.multiplyMM(parentRel, 0, invRootWorld, 0, parentWorld, 0)
                    // Orthonormalize rotational part of parentRel for safe inversion without scale skew
                    orthonormalizeUpper3x3(parentRel)
                    parentRel[12] = 0f; parentRel[13] = 0f; parentRel[14] = 0f; parentRel[15] = 1f
                    Matrix.transposeM(invParentRel, 0, parentRel, 0)
                } else {
                    Matrix.setIdentityM(parentRel, 0)
                    Matrix.setIdentityM(invParentRel, 0)
                }

                // R_char = RotateY(yaw) * RotateX(pitch) * RotateZ(roll)
                Matrix.setIdentityM(rotChar, 0)
                if (abs(yDeg) > 0.01f) Matrix.rotateM(rotChar, 0, yDeg, 0f, 1f, 0f)
                if (abs(pDeg) > 0.01f) Matrix.rotateM(rotChar, 0, pDeg, 1f, 0f, 0f)
                if (abs(rDeg) > 0.01f) Matrix.rotateM(rotChar, 0, rDeg, 0f, 0f, 1f)

                // L_delta = invParentRel * R_char * parentRel
                Matrix.multiplyMM(temp, 0, rotChar, 0, parentRel, 0)
                Matrix.multiplyMM(localRotMat, 0, invParentRel, 0, temp, 0)

                val tx = localMat[12]
                val ty = localMat[13]
                val tz = localMat[14]
                localMat[12] = 0f; localMat[13] = 0f; localMat[14] = 0f
                Matrix.multiplyMM(temp, 0, localRotMat, 0, localMat, 0)
                temp[12] = tx; temp[13] = ty; temp[14] = tz; temp[15] = 1f
                tm.setTransform(inst, temp)
            }
        }
    }

    /**
     * Projects any named joint in [asset] into normalized `[0..1, 0..1]` viewport screen coordinates
     * so Pose Mode can render an interactive gizmo ring directly over the active joint!
     */
    fun projectBoneToScreenNormalized(
        engine: Engine,
        asset: FilamentAsset,
        boneName: String,
        cameraEye: DoubleArray,
        cameraCenter: DoubleArray,
        cameraUp: DoubleArray,
        fovVerticalDeg: Double,
        viewportAspect: Double,
    ): Pair<Float, Float>? {
        val entity = asset.getFirstEntityByName(boneName)
        if (entity == 0) return null
        val tm = engine.transformManager
        val inst = tm.getInstance(entity)
        if (inst == 0) return null
        val worldMat = FloatArray(16)
        tm.getWorldTransform(inst, worldMat)
        val wx = worldMat[12]
        val wy = worldMat[13]
        val wz = worldMat[14]

        val viewMat = FloatArray(16)
        Matrix.setLookAtM(
            viewMat, 0,
            cameraEye[0].toFloat(), cameraEye[1].toFloat(), cameraEye[2].toFloat(),
            cameraCenter[0].toFloat(), cameraCenter[1].toFloat(), cameraCenter[2].toFloat(),
            cameraUp[0].toFloat(), cameraUp[1].toFloat(), cameraUp[2].toFloat(),
        )
        val projMat = FloatArray(16)
        Matrix.perspectiveM(
            projMat, 0,
            fovVerticalDeg.toFloat(),
            viewportAspect.toFloat().coerceIn(0.25f, 4f),
            0.05f, 120f,
        )
        val vpMat = FloatArray(16)
        Matrix.multiplyMM(vpMat, 0, projMat, 0, viewMat, 0)
        val worldPt = floatArrayOf(wx, wy, wz, 1f)
        val clipPt = FloatArray(4)
        Matrix.multiplyMV(clipPt, 0, vpMat, 0, worldPt, 0)
        if (clipPt[3] <= 0.001f) return null
        val ndcX = clipPt[0] / clipPt[3]
        val ndcY = clipPt[1] / clipPt[3]
        val u = (ndcX + 1f) * 0.5f
        val v = (1f - ndcY) * 0.5f
        return u to v
    }

    /**
     * Picks the closest manipulable joint on [asset] to a normalized `[0..1, 0..1]` tap point.
     */
    fun findNearestManipulableBone(
        engine: Engine,
        asset: FilamentAsset,
        tapNormX: Float,
        tapNormY: Float,
        cameraEye: DoubleArray,
        cameraCenter: DoubleArray,
        cameraUp: DoubleArray,
        fovVerticalDeg: Double,
        viewportAspect: Double,
    ): String? {
        val candidates = listOf(
            "head", "neck", "spine_02", "spine_01", "pelvis",
            "upperarm_l", "lowerarm_l", "hand_l",
            "upperarm_r", "lowerarm_r", "hand_r",
            "ear_01_l", "ear_01_r",
            "legA_01", "legA_04", "legA_07",
            "legB_01_l", "legB_04_l", "legB_07_l",
            "legB_01_r", "legB_04_r", "legB_07_r",
            "legC_01_l", "legC_04_l", "legC_07_l",
            "legC_01_r", "legC_04_r", "legC_07_r",
            "legD_01", "legD_04", "legD_07",
        )
        var bestName: String? = null
        var bestDist = 0.14f
        for (bone in candidates) {
            val pt = projectBoneToScreenNormalized(
                engine, asset, bone, cameraEye, cameraCenter, cameraUp, fovVerticalDeg, viewportAspect,
            ) ?: continue
            val d = hypot(pt.first - tapNormX, pt.second - tapNormY)
            if (d < bestDist) {
                bestDist = d
                bestName = bone
            }
        }
        return bestName
    }

    fun groupForBoneName(boneName: String): PoseBoneGroup {
        return PoseBoneGroup.entries.firstOrNull { grp ->
            grp != PoseBoneGroup.SINGLE_BONE && boneName in grp.boneNames
        } ?: PoseBoneGroup.SINGLE_BONE
    }

    @Suppress("UNCHECKED_CAST")
    private fun readScalarFloatAccessor(
        accessors: List<Any?>,
        bufferViews: List<Any?>,
        bin: ByteArray,
        accessorIdx: Int,
    ): FloatArray? {
        val acc = accessors.getOrNull(accessorIdx) as? Map<String, Any?> ?: return null
        val compType = (acc["componentType"] as? Number)?.toInt() ?: -1
        val typeStr = acc["type"] as? String ?: ""
        if (compType != 5126 || typeStr != "SCALAR") return null
        val count = (acc["count"] as? Number)?.toInt() ?: 0
        val bvIdx = (acc["bufferView"] as? Number)?.toInt() ?: -1
        val bv = bufferViews.getOrNull(bvIdx) as? Map<String, Any?> ?: return null
        val byteOffset = ((bv["byteOffset"] as? Number)?.toInt() ?: 0) + ((acc["byteOffset"] as? Number)?.toInt() ?: 0)
        val stride = ((bv["byteStride"] as? Number)?.toInt() ?: 4).coerceAtLeast(4)
        if (count <= 0 || byteOffset + (count - 1) * stride + 4 > bin.size) return null

        val out = FloatArray(count)
        val bb = ByteBuffer.wrap(bin).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until count) {
            out[i] = bb.getFloat(byteOffset + i * stride)
        }
        return out
    }

    @Suppress("UNCHECKED_CAST")
    private fun readQuatVec4Accessor(
        accessors: List<Any?>,
        bufferViews: List<Any?>,
        bin: ByteArray,
        accessorIdx: Int,
    ): Array<FloatArray>? {
        val acc = accessors.getOrNull(accessorIdx) as? Map<String, Any?> ?: return null
        val compType = (acc["componentType"] as? Number)?.toInt() ?: -1
        val typeStr = acc["type"] as? String ?: ""
        if (compType != 5126 || typeStr != "VEC4") return null
        val count = (acc["count"] as? Number)?.toInt() ?: 0
        val bvIdx = (acc["bufferView"] as? Number)?.toInt() ?: -1
        val bv = bufferViews.getOrNull(bvIdx) as? Map<String, Any?> ?: return null
        val byteOffset = ((bv["byteOffset"] as? Number)?.toInt() ?: 0) + ((acc["byteOffset"] as? Number)?.toInt() ?: 0)
        val stride = ((bv["byteStride"] as? Number)?.toInt() ?: 16).coerceAtLeast(16)
        if (count <= 0 || byteOffset + (count - 1) * stride + 16 > bin.size) return null

        val bb = ByteBuffer.wrap(bin).order(ByteOrder.LITTLE_ENDIAN)
        return Array(count) { i ->
            val p = byteOffset + i * stride
            val x = bb.getFloat(p)
            val y = bb.getFloat(p + 4)
            val z = bb.getFloat(p + 8)
            val w = bb.getFloat(p + 12)
            normalizeQuat(floatArrayOf(x, y, z, w))
        }
    }

    private class MiniJsonParser(private val src: String) {
        private var pos = 0

        fun parse(): Any? {
            skipWs()
            return parseValue()
        }

        private fun skipWs() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }

        private fun parseValue(): Any? {
            skipWs()
            if (pos >= src.length) return null
            return when (src[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> { pos += 4; true }
                'f' -> { pos += 5; false }
                'n' -> { pos += 4; null }
                else -> parseNumber()
            }
        }

        private fun parseObject(): Map<String, Any?> {
            pos++ // '{'
            val map = linkedMapOf<String, Any?>()
            skipWs()
            if (pos < src.length && src[pos] == '}') {
                pos++
                return map
            }
            while (pos < src.length) {
                skipWs()
                val key = parseString()
                skipWs()
                if (pos < src.length && src[pos] == ':') pos++
                val value = parseValue()
                map[key] = value
                skipWs()
                if (pos < src.length && src[pos] == ',') {
                    pos++
                } else {
                    if (pos < src.length && src[pos] == '}') pos++
                    break
                }
            }
            return map
        }

        private fun parseArray(): List<Any?> {
            pos++ // '['
            val list = mutableListOf<Any?>()
            skipWs()
            if (pos < src.length && src[pos] == ']') {
                pos++
                return list
            }
            while (pos < src.length) {
                list.add(parseValue())
                skipWs()
                if (pos < src.length && src[pos] == ',') {
                    pos++
                } else {
                    if (pos < src.length && src[pos] == ']') pos++
                    break
                }
            }
            return list
        }

        private fun parseString(): String {
            if (pos < src.length && src[pos] == '"') pos++
            val sb = StringBuilder()
            while (pos < src.length) {
                val c = src[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= src.length) break
                        when (val esc = src[pos++]) {
                            '"', '\\', '/' -> sb.append(esc)
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 <= src.length) {
                                    val code = src.substring(pos, pos + 4).toIntOrNull(16)
                                    if (code != null) sb.append(code.toChar())
                                    pos += 4
                                }
                            }
                            else -> sb.append(esc)
                        }
                    }
                    else -> sb.append(c)
                }
            }
            return sb.toString()
        }

        private fun parseNumber(): Number {
            val start = pos
            while (pos < src.length) {
                val c = src[pos]
                if (c in '0'..'9' || c == '-' || c == '+' || c == '.' || c == 'e' || c == 'E') {
                    pos++
                } else break
            }
            val token = src.substring(start, pos)
            return if (token.contains('.') || token.contains('e') || token.contains('E')) {
                token.toDoubleOrNull() ?: 0.0
            } else {
                token.toLongOrNull() ?: 0L
            }
        }
    }

    private fun normalizeQuat(q: FloatArray): FloatArray {
        val len = sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2] + q[3] * q[3]).coerceAtLeast(1e-6f)
        return floatArrayOf(q[0] / len, q[1] / len, q[2] / len, q[3] / len)
    }

    private fun slerpQuat(a: FloatArray, b: FloatArray, t: Float): FloatArray {
        var bx = b[0]; var by = b[1]; var bz = b[2]; var bw = b[3]
        var dot = a[0] * bx + a[1] * by + a[2] * bz + a[3] * bw
        if (dot < 0f) {
            dot = -dot
            bx = -bx; by = -by; bz = -bz; bw = -bw
        }
        return if (dot > 0.9995f) {
            normalizeQuat(
                floatArrayOf(
                    a[0] + t * (bx - a[0]),
                    a[1] + t * (by - a[1]),
                    a[2] + t * (bz - a[2]),
                    a[3] + t * (bw - a[3]),
                )
            )
        } else {
            val theta0 = acos(dot.coerceIn(-1f, 1f))
            val sinTheta0 = sin(theta0).coerceAtLeast(1e-5f)
            val theta = theta0 * t
            val s0 = sin(theta0 - theta) / sinTheta0
            val s1 = sin(theta) / sinTheta0
            normalizeQuat(
                floatArrayOf(
                    s0 * a[0] + s1 * bx,
                    s0 * a[1] + s1 * by,
                    s0 * a[2] + s1 * bz,
                    s0 * a[3] + s1 * bw,
                )
            )
        }
    }

    private fun quatToMatrix(qx: Float, qy: Float, qz: Float, qw: Float, out: FloatArray) {
        val xx = qx * qx; val yy = qy * qy; val zz = qz * qz
        val xy = qx * qy; val xz = qx * qz; val yz = qy * qz
        val wx = qw * qx; val wy = qw * qy; val wz = qw * qz
        out[0] = 1f - 2f * (yy + zz); out[1] = 2f * (xy + wz); out[2] = 2f * (xz - wy); out[3] = 0f
        out[4] = 2f * (xy - wz); out[5] = 1f - 2f * (xx + zz); out[6] = 2f * (yz + wx); out[7] = 0f
        out[8] = 2f * (xz + wy); out[9] = 2f * (yz - wx); out[10] = 1f - 2f * (xx + yy); out[11] = 0f
        out[12] = 0f; out[13] = 0f; out[14] = 0f; out[15] = 1f
    }

    private fun orthonormalizeUpper3x3(m: FloatArray) {
        var x0 = m[0]; var x1 = m[1]; var x2 = m[2]
        val xl = sqrt(x0 * x0 + x1 * x1 + x2 * x2).coerceAtLeast(1e-6f)
        x0 /= xl; x1 /= xl; x2 /= xl

        var y0 = m[4]; var y1 = m[5]; var y2 = m[6]
        val dot = x0 * y0 + x1 * y1 + x2 * y2
        y0 -= dot * x0; y1 -= dot * x1; y2 -= dot * x2
        val yl = sqrt(y0 * y0 + y1 * y1 + y2 * y2).coerceAtLeast(1e-6f)
        y0 /= yl; y1 /= yl; y2 /= yl

        val z0 = x1 * y2 - x2 * y1
        val z1 = x2 * y0 - x0 * y2
        val z2 = x0 * y1 - x1 * y0

        m[0] = x0; m[1] = x1; m[2] = x2
        m[4] = y0; m[5] = y1; m[6] = y2
        m[8] = z0; m[9] = z1; m[10] = z2
    }

    /** Loads a pose entry directly from an app-internal `.json` or `.glb` file. */
    fun loadPoseFromFile(file: File): CustomPoseEntry? {
        return if (file.extension.equals("json", ignoreCase = true)) {
            deserializePoseFromJson(file.readText())
        } else if (file.extension.equals("glb", ignoreCase = true)) {
            parseStaticPoseFromGlb(
                bytes = file.readBytes(),
                id = "blender_pose_${file.nameWithoutExtension}",
                name = file.nameWithoutExtension.replace('_', ' '),
                category = PoseSourceCategory.CUSTOM_BLENDER,
            ).getOrNull()
        } else {
            null
        }
    }
}
