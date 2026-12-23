package com.kozo.kozoedge.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HardwareRamAdvisorTest {
    private val gib = 1024L * 1024L * 1024L

    @Test
    fun detectTierFromBytes_accountsForKernelAndGpuCarveouts() {
        assertEquals(RamTier.GB_4, HardwareRamAdvisor.detectTierFromBytes((3.6 * gib).toLong()))
        assertEquals(RamTier.GB_6, HardwareRamAdvisor.detectTierFromBytes((5.5 * gib).toLong()))
        assertEquals(RamTier.GB_8, HardwareRamAdvisor.detectTierFromBytes((7.4 * gib).toLong()))
        assertEquals(RamTier.GB_12, HardwareRamAdvisor.detectTierFromBytes((11.2 * gib).toLong()))
        assertEquals(RamTier.GB_16, HardwareRamAdvisor.detectTierFromBytes((15.1 * gib).toLong()))
    }

    @Test
    fun effectiveRamTier_prefersManualOverrideAndRevertsWhenNull() {
        val detected = (7.5 * gib).toLong() // 8 GB device
        assertEquals(RamTier.GB_8, HardwareRamAdvisor.effectiveRamTier(detected, null))
        assertEquals(RamTier.GB_4, HardwareRamAdvisor.effectiveRamTier(detected, 4))
        assertEquals(RamTier.GB_16, HardwareRamAdvisor.effectiveRamTier(detected, 16))
    }

    @Test
    fun evaluateFit_classifiesRecommendedTightFitAndExceedsRam() {
        assertEquals(HardwareFit.RECOMMENDED, HardwareRamAdvisor.evaluateFit(effectiveRamGb = 8, minRamGb = 6, recommendedRamGb = 8))
        assertEquals(HardwareFit.TIGHT_FIT, HardwareRamAdvisor.evaluateFit(effectiveRamGb = 6, minRamGb = 6, recommendedRamGb = 8))
        assertEquals(HardwareFit.EXCEEDS_RAM, HardwareRamAdvisor.evaluateFit(effectiveRamGb = 4, minRamGb = 6, recommendedRamGb = 8))
    }

    @Test
    fun rankCatalog_prioritizesRecommendedBeforeTightFitAndExceedsRam() {
        val ranked4Gb = HardwareRamAdvisor.rankCatalog(ModelCatalog.ITEMS, effectiveRamGb = 4)
        assertEquals(HardwareFit.RECOMMENDED, ranked4Gb.first().fit)
        assertEquals(HardwareFit.EXCEEDS_RAM, ranked4Gb.last().fit)
        val priorities4Gb = ranked4Gb.map { it.fit.sortPriority }
        assertEquals(priorities4Gb.sorted(), priorities4Gb)

        // On 4 GB RAM, Gemma 4 12B (minRamGb=12) MUST be flagged EXCEEDS_RAM.
        val gemma12On4Gb = ranked4Gb.first { it.item.id == "cat_gemma4_12b" }
        assertEquals(HardwareFit.EXCEEDS_RAM, gemma12On4Gb.fit)

        // On 16 GB RAM, every catalog model including Gemma 4 12B fits as RECOMMENDED and leads the list.
        val ranked16Gb = HardwareRamAdvisor.rankCatalog(ModelCatalog.ITEMS, effectiveRamGb = 16)
        assertTrue(ranked16Gb.all { it.fit == HardwareFit.RECOMMENDED })
        assertEquals("cat_gemma4_12b", ranked16Gb.first().item.id)
    }
}
