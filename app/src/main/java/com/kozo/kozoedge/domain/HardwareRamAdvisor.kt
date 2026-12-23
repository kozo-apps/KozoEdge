package com.kozo.kozoedge.domain

import android.app.ActivityManager
import android.content.Context
import java.io.File
import java.util.Locale

enum class RamTier(val gb: Int, val label: String) {
    GB_4(4, "4 GB"),
    GB_6(6, "6 GB"),
    GB_8(8, "8 GB"),
    GB_12(12, "12 GB+"),
    GB_16(16, "16 GB+"),
    ;

    companion object {
        fun fromGb(gb: Int): RamTier = when {
            gb <= 4 -> GB_4
            gb <= 6 -> GB_6
            gb <= 8 -> GB_8
            gb <= 12 -> GB_12
            else -> GB_16
        }
    }
}

enum class HardwareFit(val label: String, val sortPriority: Int) {
    RECOMMENDED("Recommended", 0),
    TIGHT_FIT("Tight Fit", 1),
    EXCEEDS_RAM("Exceeds RAM", 2),
}

data class RankedCatalogModel(
    val item: CuratedModelCatalogItem,
    val fit: HardwareFit,
)

/**
 * Pure Kotlin hardware-RAM fit classifier and catalog ranker.
 */
object HardwareRamAdvisor {
    private const val BYTES_PER_GIB = 1024.0 * 1024.0 * 1024.0

    /**
     * Maps Android [ActivityManager.MemoryInfo.totalMem] bytes to a marketing RAM tier,
     * accounting for kernel, modem, and GPU memory carveouts (e.g., ~7.4 GiB on an 8 GB phone).
     */
    fun detectTierFromBytes(totalMemBytes: Long): RamTier {
        val gib = totalMemBytes.coerceAtLeast(0L) / BYTES_PER_GIB
        return when {
            gib < 5.0 -> RamTier.GB_4
            gib < 7.0 -> RamTier.GB_6
            gib < 10.0 -> RamTier.GB_8
            gib < 14.0 -> RamTier.GB_12
            else -> RamTier.GB_16
        }
    }

    fun effectiveRamTier(detectedBytes: Long, manualOverrideGb: Int?): RamTier {
        return if (manualOverrideGb != null) {
            RamTier.fromGb(manualOverrideGb)
        } else {
            detectTierFromBytes(detectedBytes)
        }
    }

    fun evaluateFit(
        effectiveRamGb: Int,
        minRamGb: Int,
        recommendedRamGb: Int,
    ): HardwareFit {
        return when {
            effectiveRamGb < minRamGb -> HardwareFit.EXCEEDS_RAM
            effectiveRamGb >= recommendedRamGb -> HardwareFit.RECOMMENDED
            else -> HardwareFit.TIGHT_FIT
        }
    }

    /**
     * Ranks catalog entries by hardware fit:
     * 1. `Recommended` first, sorted by highest capability (`recommendedRamGb` desc, `sizeBytes` desc)
     * 2. `Tight Fit` second, sorted smallest-first (`minRamGb` asc, `sizeBytes` asc)
     * 3. `Exceeds RAM` last, sorted smallest-first (`minRamGb` asc, `sizeBytes` asc)
     */
    fun rankCatalog(
        catalog: List<CuratedModelCatalogItem>,
        effectiveRamGb: Int,
    ): List<RankedCatalogModel> {
        val ranked = catalog.map { item ->
            RankedCatalogModel(
                item = item,
                fit = evaluateFit(
                    effectiveRamGb = effectiveRamGb,
                    minRamGb = item.minRamGb,
                    recommendedRamGb = item.recommendedRamGb,
                ),
            )
        }
        return ranked.sortedWith { a, b ->
            val fitCmp = a.fit.sortPriority.compareTo(b.fit.sortPriority)
            if (fitCmp != 0) return@sortedWith fitCmp

            if (a.fit == HardwareFit.RECOMMENDED) {
                val recCmp = b.item.recommendedRamGb.compareTo(a.item.recommendedRamGb)
                if (recCmp != 0) return@sortedWith recCmp
                b.item.sizeBytes.compareTo(a.item.sizeBytes)
            } else {
                val minCmp = a.item.minRamGb.compareTo(b.item.minRamGb)
                if (minCmp != 0) return@sortedWith minCmp
                a.item.sizeBytes.compareTo(b.item.sizeBytes)
            }
        }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 MB"
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1024.0) {
            String.format(Locale.US, "%.2f GB", mb / 1024.0)
        } else {
            String.format(Locale.US, "%.0f MB", mb)
        }
    }

    fun formatDetectedRamGb(totalMemBytes: Long): String {
        val gib = totalMemBytes.coerceAtLeast(0L) / BYTES_PER_GIB
        return String.format(Locale.US, "%.1f GB", gib)
    }
}

object DeviceRamDetector {
    fun detectTotalRamBytes(context: Context): Long {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            ?: return 4L * 1024L * 1024L * 1024L
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        return info.totalMem
    }

    /**
     * Checks whether vendor NPU accelerator libraries exist in the app's native library directory.
     */
    fun isNpuLibraryPresent(context: Context): Boolean {
        val dir = context.applicationInfo.nativeLibraryDir?.let { File(it) } ?: return false
        if (!dir.exists() || !dir.isDirectory) return false
        val files = dir.listFiles().orEmpty()
        return files.any { file ->
            val name = file.name.lowercase(Locale.US)
            name.contains("qnn") || name.contains("neuron") || name.contains("litert_npu")
        }
    }
}
