package com.example.pet_gloopie.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.pet_gloopie.model.PetActionState
import com.example.pet_gloopie.model.PetStats
import com.example.pet_gloopie.model.RendererPrototypeMode
import com.example.pet_gloopie.model.ShaderVisualMode
import com.example.pet_gloopie.model.TimeOfDayMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONObject

/**
 * Extension property creating a single app-wide Jetpack Preferences DataStore instance.
 *
 * DataStore persists small state asynchronously off the UI thread without SharedPreferences'
 * blocking disk I/O pitfalls.
 */
private val Context.petDataStore: DataStore<Preferences> by preferencesDataStore(name = "gloopie_pet_state")

/**
 * Snapshot of all persisted app preferences & virtual pet state.
 */
data class PersistedAppState(
    val selectedPalId: String = "pal_gloopie",
    val selectedEnvironmentId: String = "env_meadow",
    val prototypeMode: RendererPrototypeMode = RendererPrototypeMode.PET_WORLD,
    val shaderMode: ShaderVisualMode = ShaderVisualMode.PBR_NATIVE,
    val timeOfDayMode: TimeOfDayMode = TimeOfDayMode.AUTO_SYSTEM,
    val soundMuted: Boolean = false,
    val walkSpeedScale: Float = 1.0f,
    val lookSensitivityScale: Float = 1.0f,
    val petStats: PetStats = PetStats(),
    val clipOverridesByPal: Map<String, Map<PetActionState, String>> = emptyMap(),
)

/**
 * Repository wrapping Jetpack DataStore for saving and restoring pet stats, active prototype
 * mode, shader preset, environment, and custom Pal clip overrides across app launches.
 */
class PetPreferencesRepository(private val context: Context) {

    private object Keys {
        val SELECTED_PAL_ID = stringPreferencesKey("selected_pal_id")
        val SELECTED_ENV_ID = stringPreferencesKey("selected_env_id")
        val PROTOTYPE_MODE = stringPreferencesKey("prototype_mode")
        val SHADER_MODE = stringPreferencesKey("shader_mode")
        val TIME_OF_DAY_MODE = stringPreferencesKey("time_of_day_mode")
        val SOUND_MUTED = booleanPreferencesKey("sound_muted")
        val WALK_SPEED_SCALE = floatPreferencesKey("walk_speed_scale")
        val LOOK_SENSITIVITY_SCALE = floatPreferencesKey("look_sensitivity_scale")
        val STAT_HUNGER = floatPreferencesKey("stat_hunger")
        val STAT_MOOD = floatPreferencesKey("stat_mood")
        val STAT_ENERGY = floatPreferencesKey("stat_energy")
        val STAT_AFFECTION = floatPreferencesKey("stat_affection")
        val STAT_CLEANLINESS = floatPreferencesKey("stat_cleanliness")
        val STAT_XP = intPreferencesKey("stat_xp")
        val STAT_LEVEL = intPreferencesKey("stat_level")
        val STAT_INTERACTIONS = intPreferencesKey("stat_interactions")
        val STAT_IS_SLEEPING = booleanPreferencesKey("stat_is_sleeping")
        val STAT_LAST_UPDATED_MS = longPreferencesKey("stat_last_updated_ms")
        val CLIP_OVERRIDES_JSON = stringPreferencesKey("clip_overrides_json")
    }

    val appStateFlow: Flow<PersistedAppState> = context.petDataStore.data.map { prefs ->
        val stats = PetStats(
            hunger = prefs[Keys.STAT_HUNGER] ?: 78f,
            mood = prefs[Keys.STAT_MOOD] ?: 84f,
            energy = prefs[Keys.STAT_ENERGY] ?: 88f,
            affection = prefs[Keys.STAT_AFFECTION] ?: 45f,
            cleanliness = prefs[Keys.STAT_CLEANLINESS] ?: 90f,
            xp = prefs[Keys.STAT_XP] ?: 0,
            level = prefs[Keys.STAT_LEVEL] ?: 1,
            totalInteractions = prefs[Keys.STAT_INTERACTIONS] ?: 0,
            isSleeping = prefs[Keys.STAT_IS_SLEEPING] ?: false,
            lastUpdatedEpochMs = prefs[Keys.STAT_LAST_UPDATED_MS] ?: System.currentTimeMillis(),
        )

        PersistedAppState(
            selectedPalId = prefs[Keys.SELECTED_PAL_ID] ?: "pal_gloopie",
            selectedEnvironmentId = prefs[Keys.SELECTED_ENV_ID] ?: "env_meadow",
            prototypeMode = parseEnum(prefs[Keys.PROTOTYPE_MODE], RendererPrototypeMode.PET_WORLD),
            shaderMode = parseEnum(prefs[Keys.SHADER_MODE], ShaderVisualMode.PBR_NATIVE),
            timeOfDayMode = parseEnum(prefs[Keys.TIME_OF_DAY_MODE], TimeOfDayMode.AUTO_SYSTEM),
            soundMuted = prefs[Keys.SOUND_MUTED] ?: false,
            walkSpeedScale = prefs[Keys.WALK_SPEED_SCALE] ?: 1.0f,
            lookSensitivityScale = prefs[Keys.LOOK_SENSITIVITY_SCALE] ?: 1.0f,
            petStats = stats,
            clipOverridesByPal = decodeClipOverrides(prefs[Keys.CLIP_OVERRIDES_JSON]),
        )
    }

    suspend fun saveSelectedPal(palId: String) {
        context.petDataStore.edit { it[Keys.SELECTED_PAL_ID] = palId }
    }

    suspend fun saveSelectedEnvironment(envId: String) {
        context.petDataStore.edit { it[Keys.SELECTED_ENV_ID] = envId }
    }

    suspend fun savePrototypeMode(mode: RendererPrototypeMode) {
        context.petDataStore.edit { it[Keys.PROTOTYPE_MODE] = mode.name }
    }

    suspend fun saveShaderMode(mode: ShaderVisualMode) {
        context.petDataStore.edit { it[Keys.SHADER_MODE] = mode.name }
    }

    suspend fun saveTimeOfDayMode(mode: TimeOfDayMode) {
        context.petDataStore.edit { it[Keys.TIME_OF_DAY_MODE] = mode.name }
    }

    suspend fun saveSoundMuted(muted: Boolean) {
        context.petDataStore.edit { it[Keys.SOUND_MUTED] = muted }
    }

    suspend fun saveWalkSpeedScale(scale: Float) {
        context.petDataStore.edit { it[Keys.WALK_SPEED_SCALE] = scale }
    }

    suspend fun saveLookSensitivityScale(scale: Float) {
        context.petDataStore.edit { it[Keys.LOOK_SENSITIVITY_SCALE] = scale }
    }

    suspend fun savePetStats(stats: PetStats) {
        context.petDataStore.edit { prefs ->
            prefs[Keys.STAT_HUNGER] = stats.hunger
            prefs[Keys.STAT_MOOD] = stats.mood
            prefs[Keys.STAT_ENERGY] = stats.energy
            prefs[Keys.STAT_AFFECTION] = stats.affection
            prefs[Keys.STAT_CLEANLINESS] = stats.cleanliness
            prefs[Keys.STAT_XP] = stats.xp
            prefs[Keys.STAT_LEVEL] = stats.level
            prefs[Keys.STAT_INTERACTIONS] = stats.totalInteractions
            prefs[Keys.STAT_IS_SLEEPING] = stats.isSleeping
            prefs[Keys.STAT_LAST_UPDATED_MS] = stats.lastUpdatedEpochMs
        }
    }

    suspend fun saveClipOverride(palId: String, state: PetActionState, clipName: String?) {
        context.petDataStore.edit { prefs ->
            val map = decodeClipOverrides(prefs[Keys.CLIP_OVERRIDES_JSON]).toMutableMap()
            val perPal = map[palId]?.toMutableMap() ?: mutableMapOf()
            if (clipName == null) {
                perPal.remove(state)
            } else {
                perPal[state] = clipName
            }
            if (perPal.isEmpty()) {
                map.remove(palId)
            } else {
                map[palId] = perPal
            }
            prefs[Keys.CLIP_OVERRIDES_JSON] = encodeClipOverrides(map)
        }
    }

    private inline fun <reified T : Enum<T>> parseEnum(raw: String?, fallback: T): T {
        if (raw == null) return fallback
        return runCatching { enumValueOf<T>(raw) }.getOrDefault(fallback)
    }

    private fun decodeClipOverrides(rawJson: String?): Map<String, Map<PetActionState, String>> {
        if (rawJson.isNullOrBlank()) return emptyMap()
        return runCatching {
            val root = JSONObject(rawJson)
            val result = mutableMapOf<String, Map<PetActionState, String>>()
            val palKeys = root.keys()
            while (palKeys.hasNext()) {
                val palId = palKeys.next()
                val obj = root.optJSONObject(palId) ?: continue
                val inner = mutableMapOf<PetActionState, String>()
                val stateKeys = obj.keys()
                while (stateKeys.hasNext()) {
                    val stateName = stateKeys.next()
                    val state = runCatching { PetActionState.valueOf(stateName) }.getOrNull() ?: continue
                    inner[state] = obj.optString(stateName)
                }
                result[palId] = inner
            }
            result
        }.getOrDefault(emptyMap())
    }

    private fun encodeClipOverrides(map: Map<String, Map<PetActionState, String>>): String {
        val root = JSONObject()
        for ((palId, states) in map) {
            val obj = JSONObject()
            for ((state, clipName) in states) {
                obj.put(state.name, clipName)
            }
            root.put(palId, obj)
        }
        return root.toString()
    }
}
