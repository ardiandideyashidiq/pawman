package com.rdndds.pawman.core.sysfs

import com.rdndds.pawman.core.root.RootShell

object GpuControl {
  private const val MTK_GED_UPBOUND_PATH = "/sys/module/ged/parameters/gpu_cust_upbound_freq"

  /**
   * Filters out non-GPU/broken devfreq governors (like `dummy` and MTK `apu*` governors)
   * while preserving [currentGov] if it happens to be active.
   */
  fun filterSelectableGovernors(available: List<String>, currentGov: String): List<String> {
    return available.filter { gov ->
      gov == currentGov || (gov != "dummy" && !gov.startsWith("apu"))
    }
  }

  /**
   * Converts a raw GPU frequency (Hz or kHz) to kHz for MTK GED sysfs nodes.
   */
  internal fun toKhz(rawFreq: Long): Long =
    if (rawFreq > 10_000_000L) rawFreq / 1000L else rawFreq

  suspend fun applyMaxFreq(info: GpuInfo, rawFreq: Long): Boolean {
    val path = info.maxFreqPath ?: return false
    val ok = RootShell.writeSysfs(path, rawFreq.toString())
    if (info.type == GpuType.MALI_MTK_GED && rawFreq > 0L) {
      RootShell.writeSysfs(MTK_GED_UPBOUND_PATH, toKhz(rawFreq).toString())
    }
    return ok
  }

  suspend fun applyGovernor(info: GpuInfo, governor: String): Boolean {
    val path = info.governorPath ?: return false
    if (governor.isBlank() || governor == "dummy") return false
    if (governor == "userspace" && info.type == GpuType.MALI_MTK_GED) {
      // Clear any MTK gpufreqv2 PPM ceiling clamp left by powersave before entering userspace
      RootShell.writeSysfs(path, "performance")
    }
    return RootShell.writeSysfs(path, governor)
  }
}
