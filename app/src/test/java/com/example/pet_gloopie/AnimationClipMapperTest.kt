package com.example.pet_gloopie

import com.example.pet_gloopie.animation.AnimationClipMapper
import com.example.pet_gloopie.model.PetActionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimationClipMapperTest {

    @Test
    fun mapsGloopiePlaceholderClipNamesToExpectedStates() {
        val names = listOf(
            "Idle",
            "Walk",
            "Happy_Jump",
            "Eat_Snack",
            "Sleep_Curl",
            "Wave_Greeting",
            "Aqua_Splash",
        )
        val catalog = AnimationClipMapper.buildClipCatalog(names, List(names.size) { 1.5f })

        assertEquals(0, AnimationClipMapper.resolveClipIndexForState(catalog, PetActionState.IDLE))
        assertEquals(1, AnimationClipMapper.resolveClipIndexForState(catalog, PetActionState.WALK))
        assertEquals(2, AnimationClipMapper.resolveClipIndexForState(catalog, PetActionState.HAPPY))
        assertEquals(3, AnimationClipMapper.resolveClipIndexForState(catalog, PetActionState.EAT))
        assertEquals(4, AnimationClipMapper.resolveClipIndexForState(catalog, PetActionState.SLEEP))
        assertEquals(5, AnimationClipMapper.resolveClipIndexForState(catalog, PetActionState.WAVE))
        assertEquals(6, AnimationClipMapper.resolveClipIndexForState(catalog, PetActionState.SPLASH))
    }

    @Test
    fun mapsPrimoAndUnrealStyleNamingVariantsDynamically() {
        val primoNames = listOf(
            "AS_OctopusGirl_Idle_Primo",
            "AS_OctopusGirl_Walk_Primo",
            "Joy_Dance",
            "Snack_Munch",
            "Nap_Drift",
            "Cheer_Wave",
            "Bubble_Burst",
        )
        val catalog = AnimationClipMapper.buildClipCatalog(primoNames, List(primoNames.size) { 2.0f })

        assertEquals(0, AnimationClipMapper.resolveClipIndexForState(catalog, PetActionState.IDLE))
        assertEquals(1, AnimationClipMapper.resolveClipIndexForState(catalog, PetActionState.WALK))
        assertEquals(2, AnimationClipMapper.resolveClipIndexForState(catalog, PetActionState.PLAY))
        assertEquals(3, AnimationClipMapper.resolveClipIndexForState(catalog, PetActionState.EAT))
        assertEquals(4, AnimationClipMapper.resolveClipIndexForState(catalog, PetActionState.SLEEP))
        assertEquals(5, AnimationClipMapper.resolveClipIndexForState(catalog, PetActionState.WAVE))
        assertEquals(6, AnimationClipMapper.resolveClipIndexForState(catalog, PetActionState.SPLASH))
    }

    @Test
    fun manualOverrideTakesPrecedenceOverKeywordHeuristic() {
        val names = listOf("Idle", "Walk", "Bubble_Burst")
        val catalog = AnimationClipMapper.buildClipCatalog(names, listOf(2f, 1.2f, 1.5f))

        val resolved = AnimationClipMapper.resolveClipIndexForState(
            clips = catalog,
            targetState = PetActionState.HAPPY,
            manualOverrides = mapOf(PetActionState.HAPPY to "Bubble_Burst"),
        )
        assertEquals(2, resolved)
    }

    @Test
    fun determinesLoopDefaultsCorrectly() {
        assertTrue(AnimationClipMapper.shouldLoopByDefault("AS_OctopusGirl_Idle"))
        assertTrue(AnimationClipMapper.shouldLoopByDefault("Sleep_Curl"))
        assertTrue(AnimationClipMapper.shouldLoopByDefault("Walk_Primo"))
        assertFalse(AnimationClipMapper.shouldLoopByDefault("Aqua_Splash"))
        assertFalse(AnimationClipMapper.shouldLoopByDefault("Happy_Jump"))
    }

    @Test
    fun mapsPalworldOctopusGirlUnrealClipNames() {
        val unrealNames = listOf(
            "AS_OctopusGirl_Rest02",
            "AS_OctopusGirl_Idle",
            "AS_OctopusGirl_Walk",
            "AS_OctopusGirl_SleepStart",
            "AS_OctopusGirl_SleepLoop",
            "AS_OctopusGirl_SleepEnd",
            "AS_OctopusGirl_Petting",
            "AS_OctopusGirl_Eat",
            "AS_OctopusGirl_FishingCaught",
            "AS_OctopusGirl_Encount",
            "AS_OctopusGirl_Watering",
            "AS_OctopusGirl_CommonWork",
        )
        val catalog = AnimationClipMapper.buildClipCatalog(unrealNames, List(unrealNames.size) { 1.8f })

        assertEquals(1, AnimationClipMapper.resolveClipIndexForState(catalog, PetActionState.IDLE))
        assertEquals(2, AnimationClipMapper.resolveClipIndexForState(catalog, PetActionState.WALK))
        assertEquals(4, AnimationClipMapper.resolveClipIndexForState(catalog, PetActionState.SLEEP))
        assertEquals(6, AnimationClipMapper.resolveClipIndexForState(catalog, PetActionState.HAPPY))
        assertEquals(7, AnimationClipMapper.resolveClipIndexForState(catalog, PetActionState.EAT))
        assertEquals(8, AnimationClipMapper.resolveClipIndexForState(catalog, PetActionState.PICKED_UP))
        assertEquals(9, AnimationClipMapper.resolveClipIndexForState(catalog, PetActionState.WAVE))
        assertEquals(10, AnimationClipMapper.resolveClipIndexForState(catalog, PetActionState.SPLASH))
        assertEquals(11, AnimationClipMapper.resolveClipIndexForState(catalog, PetActionState.PLAY))
        assertTrue(AnimationClipMapper.shouldLoopByDefault("AS_OctopusGirl_SleepLoop"))
        assertTrue(AnimationClipMapper.shouldLoopByDefault("AS_OctopusGirl_FishingCaught"))
        assertFalse(AnimationClipMapper.shouldLoopByDefault("AS_OctopusGirl_SleepStart"))
        assertFalse(AnimationClipMapper.shouldLoopByDefault("AS_OctopusGirl_SleepEnd"))
        assertTrue(AnimationClipMapper.shouldLoopByDefault("AS_OctopusGirl_Transport"))
    }

    @Test
    fun fallsBackGracefullyOnUnknownClipNames() {
        val catalog = AnimationClipMapper.buildClipCatalog(listOf("AnimA", "AnimB"), listOf(1f, 1f))
        val idx = AnimationClipMapper.resolveClipIndexForState(catalog, PetActionState.EAT)
        assertNotNull(idx)
        assertEquals(0, idx)
    }

    @Test
    fun hitEncountAndSplashStagesDefaultToNonLooping() {
        assertFalse(AnimationClipMapper.shouldLoopByDefault("AS_OctopusGirl_Hit"))
        assertFalse(AnimationClipMapper.shouldLoopByDefault("AS_OctopusGirl_GetUp_FrontDown"))
        assertFalse(AnimationClipMapper.shouldLoopByDefault("AS_OctopusGirl_Encount"))
        assertFalse(AnimationClipMapper.shouldLoopByDefault("AS_OctopusGirl_InkJet_Start"))
        assertFalse(AnimationClipMapper.shouldLoopByDefault("AS_OctopusGirl_InkJet_End"))
        assertTrue(AnimationClipMapper.shouldLoopByDefault("AS_OctopusGirl_InkJet_Loop"))
        assertEquals(8, com.example.pet_gloopie.model.PalEyeExpression.entries.count { it.name != "AUTO" })
    }
}
