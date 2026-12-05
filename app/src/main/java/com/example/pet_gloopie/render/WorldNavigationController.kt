package com.example.pet_gloopie.render

import com.example.pet_gloopie.model.CameraNavMode
import com.example.pet_gloopie.model.PetInteraction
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
        const val PAL_WALK_SPEED_MPS = 1.65f
        const val BASE_PLAYER_WALK_SPEED_MPS = 1.15f
        const val BASE_LOOK_YAW_RAD_PER_PX = 0.0018f
        const val BASE_LOOK_PITCH_RAD_PER_PX = 0.0014f

        /**
         * Interactive hotspots positioned symmetrically around the island plazas matching the
         * landmark geometry generated in `tools/generate_placeholder_glbs.py`.
         */
        val WORLD_STATIONS: List<WorldStation> = listOf(
            WorldStation("station_nap", "Nap Mat", -2.3f, -1.6f, PetInteraction.NAP),
            WorldStation("station_snack", "Snack Stump", 2.2f, -1.4f, PetInteraction.FEED),
            WorldStation("station_tidepool", "Tidepool", 2.0f, 1.8f, PetInteraction.SPLASH),
            WorldStation("station_play", "Play Ring", -1.9f, 1.6f, PetInteraction.PLAY),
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

    // --- Gloopie Locomotion State (Waypoint-driven, zero endless circles) ---
    var palX: Float = 0f
    var palZ: Float = 0f
    var palYawDeg: Float = 0f
    var palWalkingToTarget: Boolean = false
        private set
    private var targetPalX: Float = 0f
    private var targetPalZ: Float = 0f
    private var pendingArrivalAction: (() -> Unit)? = null

    fun triggerHandReach() {
        handReachTimerSec = 0.55f
    }

    fun walkPalToPoint(
        x: Float,
        z: Float,
        onArrived: (() -> Unit)? = null,
    ) {
        val clampedR = hypot(x, z).coerceAtLeast(1e-4f)
        val scale = if (clampedR > ISLAND_MOVE_RADIUS) ISLAND_MOVE_RADIUS / clampedR else 1f
        targetPalX = x * scale
        targetPalZ = z * scale
        pendingArrivalAction = onArrived
        palWalkingToTarget = hypot(targetPalX - palX, targetPalZ - palZ) > 0.12f
        if (!palWalkingToTarget) {
            pendingArrivalAction?.invoke()
            pendingArrivalAction = null
        }
    }

    fun cancelPalWalk() {
        palWalkingToTarget = false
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

                val speed = BASE_PLAYER_WALK_SPEED_MPS * moveSpeedScale.coerceIn(0.25f, 2.5f)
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

        // Advance Gloopie smoothly toward tapped waypoint (and invoke arrival action once)
        if (palWalkingToTarget) {
            val dx = targetPalX - palX
            val dz = targetPalZ - palZ
            val dist = hypot(dx, dz)
            if (dist <= 0.10f) {
                palX = targetPalX
                palZ = targetPalZ
                palWalkingToTarget = false
                // Turn gently back toward visitor/front once arrived
                val lookX = playerX - palX
                val lookZ = playerZ - palZ
                if (hypot(lookX, lookZ) > 0.25f) {
                    palYawDeg = Math.toDegrees(atan2(lookX.toDouble(), lookZ.toDouble())).toFloat()
                }
                val action = pendingArrivalAction
                pendingArrivalAction = null
                action?.invoke()
            } else {
                val stepDist = (PAL_WALK_SPEED_MPS * dtSec).coerceAtMost(dist)
                palX += (dx / dist) * stepDist
                palZ += (dz / dist) * stepDist
                palYawDeg = Math.toDegrees(atan2(dx.toDouble(), dz.toDouble())).toFloat()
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

    /** Matches a ground tap against our 4 interactive stations if within 1.15m. */
    fun findStationNear(hitX: Float, hitZ: Float): WorldStation? {
        return WORLD_STATIONS.minByOrNull { hypot(it.worldX - hitX, it.worldZ - hitZ) }
            ?.takeIf { hypot(it.worldX - hitX, it.worldZ - hitZ) <= 1.15f }
    }
}
