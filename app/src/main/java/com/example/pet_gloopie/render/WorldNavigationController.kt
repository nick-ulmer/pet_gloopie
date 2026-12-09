package com.example.pet_gloopie.render

import com.example.pet_gloopie.model.CameraNavMode
import com.example.pet_gloopie.model.PetInteraction
import com.example.pet_gloopie.model.WorldItemKind
import com.example.pet_gloopie.model.WorldStation
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.tan

/**
 * Coordinates camera navigation ([CameraNavMode.ORBIT], [CameraNavMode.FIRST_PERSON],
 * [CameraNavMode.THIRD_PERSON]), ground/station tap raycasting, player/avatar movement, and
 * non-looping waypoint locomotion for Gloopie inside the explorable island dioramas.
 */
class WorldNavigationController {

    companion object {
        const val ISLAND_MOVE_RADIUS = 6.8f
        const val PAL_WALK_SPEED_MPS = 0.85f
        const val BASE_PLAYER_WALK_SPEED_MPS = 2.10f
        const val BASE_LOOK_YAW_RAD_PER_PX = 0.0018f
        const val BASE_LOOK_PITCH_RAD_PER_PX = 0.0014f

        /**
         * Interactive hotspots positioned symmetrically around the island plazas matching the
         * landmark geometry generated in `tools/generate_placeholder_glbs.py`.
         */
        val WORLD_STATIONS: List<WorldStation> = listOf(
            WorldStation("station_bed", "Straw Bed", -2.35f, -1.55f, PetInteraction.BED),
            WorldStation("station_nap", "Cushion", -1.05f, -2.15f, PetInteraction.NAP),
            WorldStation("station_tidepool", "Water Pool", 2.05f, 1.75f, PetInteraction.SPLASH),
            WorldStation("station_snack", "Snack Area", 2.25f, -1.15f, PetInteraction.FEED),
            WorldStation("station_play", "Play Ring", -1.90f, 1.65f, PetInteraction.PLAY),
        )
    }

    // --- Visitor (1P / 3P) Transform State ---
    var playerX: Float = 0.0f
    var playerZ: Float = 3.6f
    var playerYawRad: Float = Math.toRadians(180.0).toFloat() // Facing -Z toward Gloopie at origin
    var lookPitchRad: Float = -0.14f
    var walkBobClockSec: Float = 0f
    var handReachTimerSec: Float = 0f

    // Continuous virtual joystick input from UI (x = strafe, y = forward in [-1..1])
    var moveInputX: Float = 0f
    var moveInputY: Float = 0f

    // Adjustable user sensitivity scales (1.0f = comfortable default)
    var moveSpeedScale: Float = 1.0f
    var lookSensitivityScale: Float = 1.0f

    // Tap handler registered by active PetWorld surface for multi-touch 1P/3P overlay taps
    var onSurfaceTap: ((Float, Float) -> Unit)? = null

    // --- Interactive World Item & Gloopie Carry State ---
    var heldWorldItem: WorldItemKind? = null
    var isCarryingPal: Boolean = false
    private val itemRespawnAtMs = mutableMapOf<WorldItemKind, Long>()

    fun isWorldItemAvailableOnGround(kind: WorldItemKind, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (heldWorldItem == kind) return false
        return nowMs >= (itemRespawnAtMs[kind] ?: 0L)
    }

    fun markWorldItemRespawn(kind: WorldItemKind, delayMs: Long = 5000L) {
        itemRespawnAtMs[kind] = System.currentTimeMillis() + delayMs
    }

    // --- Gloopie Locomotion State (Waypoint-driven, zero endless circles) ---
    var palX: Float = 0f
    var palZ: Float = 0f
    var palYawDeg: Float = 0f
    var palWalkingToTarget: Boolean = false
        private set
    private var targetPalX: Float = 0f
    private var targetPalZ: Float = 0f
    private var desiredPalYawDeg: Float? = null
    private var turnBackOnArrival: Boolean = false
    private var pendingArrivalAction: (() -> Unit)? = null

    fun triggerHandReach() {
        handReachTimerSec = 0.55f
    }

    fun walkPalToPoint(
        x: Float,
        z: Float,
        facePlayerOnArrival: Boolean = false,
        onArrived: (() -> Unit)? = null,
    ) {
        val clampedR = hypot(x, z).coerceAtLeast(1e-4f)
        val scale = if (clampedR > ISLAND_MOVE_RADIUS) ISLAND_MOVE_RADIUS / clampedR else 1f
        targetPalX = x * scale
        targetPalZ = z * scale
        turnBackOnArrival = facePlayerOnArrival
        pendingArrivalAction = onArrived
        palWalkingToTarget = hypot(targetPalX - palX, targetPalZ - palZ) > 0.12f
        if (!palWalkingToTarget) {
            if (facePlayerOnArrival) {
                val lookX = playerX - palX
                val lookZ = playerZ - palZ
                if (hypot(lookX, lookZ) > 0.25f) {
                    desiredPalYawDeg = Math.toDegrees(atan2(lookX.toDouble(), lookZ.toDouble())).toFloat()
                }
            }
            pendingArrivalAction?.invoke()
            pendingArrivalAction = null
        }
    }

    fun cancelPalWalk() {
        palWalkingToTarget = false
        turnBackOnArrival = false
        desiredPalYawDeg = null
        pendingArrivalAction = null
    }

    fun applyLookDrag(deltaXPx: Float, deltaYPx: Float) {
        val sens = lookSensitivityScale.coerceIn(0.2f, 2.5f)
        playerYawRad -= deltaXPx * BASE_LOOK_YAW_RAD_PER_PX * sens
        lookPitchRad = (lookPitchRad - deltaYPx * BASE_LOOK_PITCH_RAD_PER_PX * sens).coerceIn(-0.68f, 0.55f)
    }

    fun resetVisitorPosition() {
        playerX = 0.0f
        playerZ = 3.6f
        playerYawRad = Math.toRadians(180.0).toFloat()
        lookPitchRad = -0.14f
    }

    /**
     * Advances player/avatar movement, hand reach animation, and Gloopie's waypoint locomotion.
     */
    fun step(dtSec: Float, navMode: CameraNavMode) {
        if (handReachTimerSec > 0f) {
            handReachTimerSec = (handReachTimerSec - dtSec).coerceAtLeast(0f)
        }

        // Advance visitor position when in 1P or 3P exploration modes
        if (navMode != CameraNavMode.ORBIT) {
            val mag = hypot(moveInputX, moveInputY)
            if (mag > 0.05f) {
                walkBobClockSec += dtSec * 8.5f
                val fwdX = sin(playerYawRad)
                val fwdZ = cos(playerYawRad)
                val rightX = -cos(playerYawRad)
                val rightZ = sin(playerYawRad)

                val speed = BASE_PLAYER_WALK_SPEED_MPS * moveSpeedScale.coerceIn(0.25f, 3.0f)
                val vx = (fwdX * moveInputY + rightX * moveInputX) * speed * dtSec
                val vz = (fwdZ * moveInputY + rightZ * moveInputX) * speed * dtSec
                val nextX = playerX + vx
                val nextZ = playerZ + vz
                val dist = hypot(nextX, nextZ)
                if (dist <= ISLAND_MOVE_RADIUS) {
                    playerX = nextX
                    playerZ = nextZ
                } else {
                    playerX = nextX * (ISLAND_MOVE_RADIUS / dist)
                    playerZ = nextZ * (ISLAND_MOVE_RADIUS / dist)
                }
            }
        }

        // Advance Gloopie smoothly when carried by player or walking toward a waypoint
        if (isCarryingPal) {
            palWalkingToTarget = false
            pendingArrivalAction = null
            if (navMode == CameraNavMode.FIRST_PERSON) {
                val forwardDist = 3.15f
                val downOffset = 0.92f
                val horizDist = (forwardDist * cos(lookPitchRad) + downOffset * sin(lookPitchRad)).coerceIn(1.25f, 3.35f)
                val rightX = -cos(playerYawRad)
                val rightZ = sin(playerYawRad)
                palX = playerX + sin(playerYawRad) * horizDist + rightX * (-0.26f)
                palZ = playerZ + cos(playerYawRad) * horizDist + rightZ * (-0.26f)
                palYawDeg = Math.toDegrees(playerYawRad.toDouble()).toFloat() + 180f
            } else if (navMode == CameraNavMode.THIRD_PERSON) {
                val carryDist = 0.78f
                palX = playerX + sin(playerYawRad) * carryDist
                palZ = playerZ + cos(playerYawRad) * carryDist
                palYawDeg = Math.toDegrees(playerYawRad.toDouble()).toFloat() + 180f
            }
        } else if (palWalkingToTarget) {
            val dx = targetPalX - palX
            val dz = targetPalZ - palZ
            val dist = hypot(dx, dz)
            if (dist <= 0.10f) {
                palX = targetPalX
                palZ = targetPalZ
                palWalkingToTarget = false
                if (turnBackOnArrival) {
                    val lookX = playerX - palX
                    val lookZ = playerZ - palZ
                    if (hypot(lookX, lookZ) > 0.25f) {
                        desiredPalYawDeg = Math.toDegrees(atan2(lookX.toDouble(), lookZ.toDouble())).toFloat()
                    }
                } else {
                    desiredPalYawDeg = null
                }
                turnBackOnArrival = false
                val action = pendingArrivalAction
                pendingArrivalAction = null
                action?.invoke()
            } else {
                val targetYaw = Math.toDegrees(atan2(dx.toDouble(), dz.toDouble())).toFloat()
                desiredPalYawDeg = targetYaw
                val yawDiff = ((targetYaw - palYawDeg + 540f) % 360f) - 180f
                // Turn cleanly toward travel heading before striding at full speed (prevents sideways crab-walking)
                val alignFactor = cos(Math.toRadians(kotlin.math.abs(yawDiff).coerceAtMost(90f).toDouble())).toFloat().coerceIn(0.16f, 1.0f)
                val stepDist = (PAL_WALK_SPEED_MPS * alignFactor * dtSec).coerceAtMost(dist)
                palX += (dx / dist) * stepDist
                palZ += (dz / dist) * stepDist
            }
        }

        // Smooth angular turn interpolation (gentle turns matching unhurried walk glide)
        desiredPalYawDeg?.let { targetYaw ->
            val diff = ((targetYaw - palYawDeg + 540f) % 360f) - 180f
            val turnRateDegPerSec = if (palWalkingToTarget) 185f else 135f
            val maxStep = turnRateDegPerSec * dtSec.coerceAtLeast(0.001f)
            if (kotlin.math.abs(diff) <= maxStep) {
                palYawDeg = targetYaw
                if (!palWalkingToTarget) desiredPalYawDeg = null
            } else {
                palYawDeg += if (diff > 0f) maxStep else -maxStep
            }
        }
    }

    /**
     * Computes camera `(eye, center, up)` vectors for 1P or 3P navigation modes.
     */
    fun computeVisitorCamera(
        navMode: CameraNavMode,
        eyeOut: DoubleArray,
        centerOut: DoubleArray,
        upOut: DoubleArray,
    ) {
        val fwdX = sin(playerYawRad) * cos(lookPitchRad)
        val fwdY = sin(lookPitchRad)
        val fwdZ = cos(playerYawRad) * cos(lookPitchRad)

        if (navMode == CameraNavMode.FIRST_PERSON) {
            val bobY = if (hypot(moveInputX, moveInputY) > 0.05f) sin(walkBobClockSec) * 0.025f else 0f
            eyeOut[0] = playerX.toDouble()
            eyeOut[1] = (1.12f + bobY).toDouble()
            eyeOut[2] = playerZ.toDouble()

            centerOut[0] = eyeOut[0] + fwdX * 3.0
            centerOut[1] = eyeOut[1] + fwdY * 3.0
            centerOut[2] = eyeOut[2] + fwdZ * 3.0
        } else {
            // Third-Person over-shoulder chase camera behind the gray companion character
            val backDist = 3.45
            val camX = playerX - fwdX * backDist
            val camY = (1.82 - fwdY * 1.45).coerceAtLeast(0.55)
            val camZ = playerZ - fwdZ * backDist
            eyeOut[0] = camX
            eyeOut[1] = camY
            eyeOut[2] = camZ

            centerOut[0] = playerX + fwdX * 1.15
            centerOut[1] = 0.96 + fwdY * 0.7
            centerOut[2] = playerZ + fwdZ * 1.15
        }

        upOut[0] = 0.0
        upOut[1] = 1.0
        upOut[2] = 0.0
    }

    /**
     * Intersects a portrait screen tap with the ground plane `y = 0` so tapping anywhere on
     * the island or on a [WorldStation] sends Gloopie over smoothly.
     */
    fun raycastGroundPlane(
        tapX: Float,
        tapY: Float,
        viewWidth: Int,
        viewHeight: Int,
        fovVerticalDeg: Double,
        eye: DoubleArray,
        center: DoubleArray,
        up: DoubleArray,
    ): Pair<Float, Float>? {
        if (viewWidth <= 0 || viewHeight <= 0) return null
        val ndcX = (2.0 * tapX / viewWidth.toDouble()) - 1.0
        val ndcY = 1.0 - (2.0 * tapY / viewHeight.toDouble())
        val aspect = viewWidth.toDouble() / viewHeight.toDouble()
        val tanHalfFov = tan(fovVerticalDeg * 0.5 * PI / 180.0)

        // Forward = normalize(center - eye)
        var fx = center[0] - eye[0]
        var fy = center[1] - eye[1]
        var fz = center[2] - eye[2]
        val fLen = Math.sqrt(fx * fx + fy * fy + fz * fz).coerceAtLeast(1e-6)
        fx /= fLen; fy /= fLen; fz /= fLen

        // Right = normalize(forward x up)
        var rx = fy * up[2] - fz * up[1]
        var ry = fz * up[0] - fx * up[2]
        var rz = fx * up[1] - fy * up[0]
        val rLen = Math.sqrt(rx * rx + ry * ry + rz * rz).coerceAtLeast(1e-6)
        rx /= rLen; ry /= rLen; rz /= rLen

        // True Up = right x forward
        val ux = ry * fz - rz * fy
        val uy = rz * fx - rx * fz
        val uz = rx * fy - ry * fx

        val scaleX = ndcX * aspect * tanHalfFov
        val scaleY = ndcY * tanHalfFov
        val dirX = fx + rx * scaleX + ux * scaleY
        val dirY = fy + ry * scaleX + uy * scaleY
        val dirZ = fz + rz * scaleX + uz * scaleY

        if (dirY >= -1e-4) return null // Ray points above horizon
        val t = -eye[1] / dirY
        if (t <= 0.0 || t > 40.0) return null

        val hitX = (eye[0] + dirX * t).toFloat()
        val hitZ = (eye[2] + dirZ * t).toFloat()
        if (hypot(hitX, hitZ) > ISLAND_MOVE_RADIUS + 0.6f) return null
        return hitX to hitZ
    }

    /** Matches a ground tap against our interactive stations if within 1.35m. */
    fun findStationNear(hitX: Float, hitZ: Float): WorldStation? {
        return WORLD_STATIONS.minByOrNull { hypot(it.worldX - hitX, it.worldZ - hitZ) }
            ?.takeIf { hypot(it.worldX - hitX, it.worldZ - hitZ) <= 1.35f }
    }

    /** Matches a ground tap against visible world pickup items within 0.85m. */
    fun findWorldItemNear(hitX: Float, hitZ: Float, nowMs: Long = System.currentTimeMillis()): WorldItemKind? {
        var best: WorldItemKind? = null
        var bestDist = 0.85f
        for (kind in WorldItemKind.entries) {
            if (!isWorldItemAvailableOnGround(kind, nowMs)) continue
            val d = hypot(kind.homeX - hitX, kind.homeZ - hitZ)
            if (d <= bestDist) {
                bestDist = d
                best = kind
            }
        }
        return best
    }

    /** Finds the nearest available pickup item to the 1P/3P player within [maxDist]. */
    fun findNearestItemToPlayer(maxDist: Float = 1.55f, nowMs: Long = System.currentTimeMillis()): WorldItemKind? {
        var best: WorldItemKind? = null
        var bestDist = maxDist
        for (kind in WorldItemKind.entries) {
            if (!isWorldItemAvailableOnGround(kind, nowMs)) continue
            val d = hypot(kind.homeX - playerX, kind.homeZ - playerZ)
            if (d <= bestDist) {
                bestDist = d
                best = kind
            }
        }
        return best
    }

    /** Finds nearest station (`Bed`, `Cushion`, `Pool`) to the 1P/3P player within [maxDist]. */
    fun findNearestDropStationToPlayer(maxDist: Float = 1.75f): WorldStation? {
        return WORLD_STATIONS
            .filter { it.id == "station_bed" || it.id == "station_nap" || it.id == "station_tidepool" }
            .minByOrNull { hypot(it.worldX - playerX, it.worldZ - playerZ) }
            ?.takeIf { hypot(it.worldX - playerX, it.worldZ - playerZ) <= maxDist }
    }

    /** Computes contextual action pill text for HUD based on proximity and what the player holds. */
    fun computeContextualActionLabel(navMode: CameraNavMode, isPalSleeping: Boolean): String? {
        if (isCarryingPal) {
            val dropStation = if (navMode != CameraNavMode.ORBIT) findNearestDropStationToPlayer() else null
            return if (dropStation != null) {
                "Place Gloopie in ${dropStation.label}"
            } else {
                "Put Down Gloopie"
            }
        }
        heldWorldItem?.let { held ->
            return "Give ${held.displayName} to Gloopie"
        }
        if (navMode != CameraNavMode.ORBIT) {
            val nearItem = findNearestItemToPlayer(1.55f)
            val distToPal = hypot(palX - playerX, palZ - playerZ)
            if (nearItem != null && hypot(nearItem.homeX - playerX, nearItem.homeZ - playerZ) <= distToPal) {
                return "Pick Up ${nearItem.displayName}"
            }
            if (distToPal <= 1.85f) {
                return if (isPalSleeping) "Wake Gloopie" else "Pick Up Gloopie"
            }
            val nearStation = findNearestDropStationToPlayer(1.65f)
            if (nearStation != null) {
                return "Send Gloopie to ${nearStation.label}"
            }
        }
        return null
    }
}
