package com.rdndds.pawman.core.sysfs

import androidx.compose.runtime.Immutable
import com.rdndds.pawman.core.root.RootShell

@Immutable
data class CpuCluster(
  val id: Int,
  val name: String,
  val policyPath: String,
  val cores: List<Int>,
  val maxFreqKhz: Long,
)

enum class GpuType {
  ADRENO_KGSL,
  MALI_MTK_GED,
  DEVFREQ,
  KIRIN,
  UNSUPPORTED,
}

@Immutable
data class GpuInfo(
  val type: GpuType,
  val basePath: String,
  val curFreqPath: String?,
  val maxFreqPath: String?,
  val minFreqPath: String?,
  val governorPath: String?,
  val busyPath: String?,
)

@Immutable
data class PartitionInfo(
  val name: String,
  val blockDevice: String,
  val slotSuffix: String,
)

object HardwareDetectors {
  @Volatile private var cachedClusters: List<CpuCluster>? = null
  @Volatile private var cachedGpu: GpuInfo? = null
  @Volatile private var cachedPartitions: List<PartitionInfo>? = null

  suspend fun detectCpuClusters(forceRefresh: Boolean = false): List<CpuCluster> {
    if (!forceRefresh) cachedClusters?.let { return it }
    val presentRaw = RootShell.readFile("/sys/devices/system/cpu/present")
    val coreIndices = parseCpuRange(presentRaw)
      .ifEmpty { (0 until Runtime.getRuntime().availableProcessors().coerceAtLeast(1)).toList() }
    val relatedPaths = coreIndices.map {
      "/sys/devices/system/cpu/cpu$it/cpufreq/related_cpus"
    }
    val maxPaths = coreIndices.map {
      "/sys/devices/system/cpu/cpu$it/cpufreq/cpuinfo_max_freq"
    }
    val batch = RootShell.readBatch(relatedPaths + maxPaths)

    val groups = LinkedHashMap<List<Int>, Long>()
    for (i in coreIndices.indices) {
      val core = coreIndices[i]
      val related = batch[relatedPaths[i]]
        ?.split(Regex("\\s+"))
        ?.mapNotNull { it.toIntOrNull() }
        ?.sorted()
        ?.takeIf { it.isNotEmpty() }
        ?: listOf(core)
      val maxFreq = batch[maxPaths[i]]?.toLongOrNull() ?: 0L
      groups[related] = maxOf(groups[related] ?: 0L, maxFreq)
    }

    val sorted = groups.entries.sortedBy { it.value }
    return sorted.mapIndexed { idx, (cores, maxFreq) ->
      val label = when {
        sorted.size == 1 -> "CPU"
        sorted.size == 2 && idx == 0 -> "Little"
        sorted.size == 2 && idx == 1 -> "Big"
        idx == 0 -> "Silver"
        idx == sorted.lastIndex -> "Prime"
        else -> "Gold"
      }
      val leadCore = cores.first()
      CpuCluster(
        id = idx,
        name = label,
        policyPath = "/sys/devices/system/cpu/cpu$leadCore/cpufreq",
        cores = cores,
        maxFreqKhz = maxFreq,
      )
    }.also { if (it.isNotEmpty() && it.any { c -> c.maxFreqKhz > 0L }) cachedClusters = it }
  }

  suspend fun detectGpu(forceRefresh: Boolean = false): GpuInfo {
    if (!forceRefresh) cachedGpu?.let { return it }
    val adrenoBase = "/sys/class/kgsl/kgsl-3d0"
    if (RootShell.readFile("$adrenoBase/gpuclk") != null) {
      return GpuInfo(
        type = GpuType.ADRENO_KGSL,
        basePath = adrenoBase,
        curFreqPath = "$adrenoBase/gpuclk",
        maxFreqPath = "$adrenoBase/max_gpuclk",
        minFreqPath = "$adrenoBase/min_clock_mhz",
        governorPath = "$adrenoBase/devfreq/governor",
        busyPath = "$adrenoBase/gpubusy",
      ).also { cachedGpu = it }
    }
    val devfreqRes = RootShell.exec("ls -d /sys/class/devfreq/*mali* /sys/class/devfreq/*gpu* /sys/class/devfreq/*g3d* 2>/dev/null | head -n 1")
    val devfreqBase = devfreqRes.out.firstOrNull()?.trim().takeIf { !it.isNullOrEmpty() }
    if (devfreqBase != null) {
      val hasMtkGed = RootShell.readFile("/proc/gpufreqv2/gpufreq_status") != null
      val isKirin = devfreqBase.contains("gpufreq") || devfreqBase.contains("g3d")
      val gedBusy = if (hasMtkGed && RootShell.readFile("/sys/module/ged/parameters/gpu_loading") != null) {
        "/sys/module/ged/parameters/gpu_loading"
      } else {
        null
      }
      return GpuInfo(
        type = when {
          hasMtkGed -> GpuType.MALI_MTK_GED
          isKirin -> GpuType.KIRIN
          else -> GpuType.DEVFREQ
        },
        basePath = devfreqBase,
        curFreqPath = "$devfreqBase/cur_freq",
        maxFreqPath = "$devfreqBase/max_freq",
        minFreqPath = "$devfreqBase/min_freq",
        governorPath = "$devfreqBase/governor",
        busyPath = gedBusy,
      ).also { cachedGpu = it }
    }
    val genericBase = "/sys/kernel/gpu"
    if (RootShell.readFile("$genericBase/gpu_clock") != null) {
      return GpuInfo(
        type = GpuType.DEVFREQ,
        basePath = genericBase,
        curFreqPath = "$genericBase/gpu_clock",
        maxFreqPath = "$genericBase/gpu_max_clock",
        minFreqPath = "$genericBase/gpu_min_clock",
        governorPath = "$genericBase/gpu_governor",
        busyPath = "$genericBase/gpu_busy",
      )
    }
    return GpuInfo(GpuType.UNSUPPORTED, "", null, null, null, null, null)
  }

  suspend fun detectPartitions(forceRefresh: Boolean = false): List<PartitionInfo> {
    if (!forceRefresh) cachedPartitions?.let { return it }
    val slotRes = RootShell.exec(
      "s=\$(getprop ro.boot.slot_suffix); " +
        "[ -z \"\$s\" ] && s=\$(getprop ro.boot.slot); " +
        "[ -n \"\$s\" ] && [ \"\${s#_}\" = \"\$s\" ] && s=\"_\$s\"; echo \"\$s\"",
    )
    val slot = slotRes.out.firstOrNull()?.trim().orEmpty()
    val candidates = listOf("boot", "init_boot", "vendor_boot", "dtbo", "dtb")
    val found = mutableListOf<PartitionInfo>()
    for (part in candidates) {
      val nameWithSlot = if (slot.isNotEmpty()) "$part$slot" else part
      val res = RootShell.exec(
        "for p in /dev/block/by-name/$nameWithSlot /dev/block/bootdevice/by-name/$nameWithSlot " +
          "/dev/block/platform/*/by-name/$nameWithSlot /dev/block/platform/*/*/by-name/$nameWithSlot " +
          "/dev/block/by-name/$part /dev/block/platform/*/by-name/$part; do " +
          "[ -e \"\$p\" ] && echo \"\$p\" && break; done",
      )
      val dev = res.out.firstOrNull()?.trim().takeIf { !it.isNullOrEmpty() }
      if (dev != null) {
        found.add(PartitionInfo(name = part, blockDevice = dev, slotSuffix = slot))
      }
    }
    if (found.isNotEmpty()) cachedPartitions = found
    return found
  }

  internal fun parseCpuRange(raw: String?): List<Int> {
    if (raw.isNullOrBlank()) return emptyList()
    val out = mutableListOf<Int>()
    raw.trim().split(',').forEach { part ->
      val bounds = part.split('-')
      if (bounds.size == 2) {
        val start = bounds[0].toIntOrNull()
        val end = bounds[1].toIntOrNull()
        if (start != null && end != null && start <= end) {
          for (i in start..end) out.add(i)
        }
      } else {
        part.toIntOrNull()?.let { out.add(it) }
      }
    }
    return out.distinct().sorted()
  }
}
