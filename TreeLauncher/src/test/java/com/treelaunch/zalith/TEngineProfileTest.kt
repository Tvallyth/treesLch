package com.treelaunch.zalith

import com.treelaunch.zalith.tengine.GpuTier
import com.treelaunch.zalith.tengine.GpuVendor
import com.treelaunch.zalith.tengine.TEngineConfig
import com.treelaunch.zalith.tengine.TEngineCrashFallback
import com.treelaunch.zalith.tengine.TEnginePreset
import com.treelaunch.zalith.tengine.TEngineProfiles
import org.junit.Assert.*
import org.junit.Test

class TEngineProfileTest {
    @Test fun classifyKnownGpus() {
        assertEquals(
            GpuVendor.ADRENO to GpuTier.HIGH,
            TEngineProfiles.classify("Qualcomm", "Adreno (TM) 740").let { it.vendor to it.tier }
        )
        assertEquals(
            GpuVendor.ADRENO to GpuTier.LOW,
            TEngineProfiles.classify("Qualcomm", "Adreno (TM) 610").let { it.vendor to it.tier }
        )
        assertEquals(
            GpuVendor.MALI to GpuTier.LOW,
            TEngineProfiles.classify("ARM", "Mali-G52 MC2").let { it.vendor to it.tier }
        )
        assertEquals(
            GpuVendor.MALI to GpuTier.HIGH,
            TEngineProfiles.classify("ARM", "Mali-G720").let { it.vendor to it.tier }
        )
        assertEquals(
            GpuVendor.XCLIPSE to GpuTier.MID,
            TEngineProfiles.classify("Samsung", "Xclipse 530").let { it.vendor to it.tier }
        )
        assertEquals(
            GpuVendor.UNKNOWN to GpuTier.UNKNOWN,
            TEngineProfiles.classify("Google", "SwiftShader").let { it.vendor to it.tier }
        )
        assertEquals(
            GpuVendor.UNKNOWN,
            TEngineProfiles.classify(null, null).vendor
        )
    }

    @Test fun safePresetDisablesRiskyExtensionsEverywhere() {
        val current = TEngineConfig(
            enableANGLE = 3, enableExtComputeShader = true,
            enableExtTimerQuery = true, enableExtDirectStateAccess = true,
            maxGlslCacheSize = 1024, customGLVersion = 44, fsr1Setting = 2,
            angleDepthClearFixMode = 1, multidrawOrder = "compute,unroll"
        )
        for (renderer in listOf("Adreno (TM) 740", "Mali-G52", "SwiftShader")) {
            val applied = TEngineProfiles.applyPreset(
                TEngineProfiles.classify("", renderer), TEnginePreset.SAFE, current
            )
            assertEquals(75, applied.resolutionRatio)
            assertEquals(0, applied.config.enableNoError)
            assertFalse(applied.config.enableExtComputeShader)
            assertFalse(applied.config.enableExtTimerQuery)
            assertFalse(applied.config.enableExtDirectStateAccess)
            assertEquals(0, applied.config.enableANGLE)
            // Presets never own these keys.
            assertEquals(44, applied.config.customGLVersion)
            assertEquals(2, applied.config.fsr1Setting)
            assertEquals(1, applied.config.angleDepthClearFixMode)
            assertEquals("compute,unroll", applied.config.multidrawOrder)
        }
    }

    @Test fun computeNeverEnabledOnMaliPowerVrOrUnknown() {
        for (renderer in listOf("Mali-G720", "PowerVR Rogue GE8320", "SwiftShader")) {
            val applied = TEngineProfiles.applyPreset(
                TEngineProfiles.classify("", renderer),
                TEnginePreset.PERFORMANCE, TEngineConfig()
            )
            assertFalse("$renderer must not get compute", applied.config.enableExtComputeShader)
        }
        val adreno = TEngineProfiles.applyPreset(
            TEngineProfiles.classify("Qualcomm", "Adreno (TM) 740"),
            TEnginePreset.PERFORMANCE, TEngineConfig()
        )
        assertTrue(adreno.config.enableExtComputeShader)
        assertEquals(100, adreno.resolutionRatio)
        val lowMali = TEngineProfiles.applyPreset(
            TEngineProfiles.classify("ARM", "Mali-G52"),
            TEnginePreset.BALANCED, TEngineConfig()
        )
        assertEquals(75, lowMali.resolutionRatio)
        assertEquals(2, lowMali.config.enableNoError)
        assertFalse(lowMali.config.enableExtComputeShader)
    }

    @Test fun crashFallbackNeedsTwoEarlyGlCrashes() {
        val crash = "Fatal signal 11 (SIGSEGV) in libmobileglues.so"
        val first = TEngineCrashFallback.decide(0, true, 30_000, crash)
        assertEquals(1, first.count); assertFalse(first.armFallback)
        val second = TEngineCrashFallback.decide(first.count, true, 30_000, crash)
        assertTrue(second.armFallback); assertEquals(0, second.count)
    }

    @Test fun crashFallbackIgnoresLongRunsModCrashesAndOtherRenderers() {
        val crash = "SIGSEGV"
        // Survived past the early window: counter resets.
        assertEquals(0, TEngineCrashFallback.decide(1, true, 600_000, crash).count)
        // Early exit without a GL/native signature (e.g. mod error): no count.
        val mod = TEngineCrashFallback.decide(0, true, 30_000, "Mod loading has failed")
        assertEquals(0, mod.count); assertFalse(mod.armFallback)
        // GL4ES/plugin renderer: never armed.
        val other = TEngineCrashFallback.decide(1, false, 30_000, crash)
        assertFalse(other.armFallback)
    }
}
