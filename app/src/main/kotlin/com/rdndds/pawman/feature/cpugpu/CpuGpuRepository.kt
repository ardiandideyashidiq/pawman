package com.rdndds.pawman.feature.cpugpu

import com.rdndds.pawman.core.datastore.PawmanPreferences
import com.rdndds.pawman.core.root.RootShell
import com.rdndds.pawman.core.sysfs.CpuCluster
import com.rdndds.pawman.core.sysfs.GpuControl
import com.rdndds.pawman.core.sysfs.GpuInfo
import com.rdndds.pawman.core.sysfs.GpuType
import com.rdndds.pawman.core.sysfs.HardwareDetectors
import kotlinx.coroutines.flow.first

class CpuGpuRepository(private val prefs: PawmanPreferences) {
  suspend fun loadClusters(): List<ClusterControlState> {
    val clusters = HardwareDetectors.detectCpuClusters()
    return clusters.map { cluster ->
      val base = cluster.policyPath
      val batch = RootShell.readBatch(
        listOf(
          "$base/scaling_min_freq",
          "$base/scaling_max_freq",
          "$base/scaling_governor",
          "$base/scaling_available_frequencies",
          "$base/scaling_available_governors",
        ),
      )
      val minKhz = batch["$base/scaling_min_freq"]?.toLongOrNull() ?: 0L
      val maxKhz = batch["$base/scaling_max_freq"]?.toLongOrNull() ?: cluster.maxFreqKhz
      val gov = batch["$base/scaling_governor"].orEmpty()
      val freqs = batch["$base/scaling_available_frequencies"]
        ?.split(Regex("\\s+"))
        ?.mapNotNull { it.toLongOrNull() }
        ?.distinct()
        ?.sorted()
        .orEmpty()
      val govs = batch["$base/scaling_available_governors"]
        ?.split(Regex("\\s+"))
        ?.filter { it.isNotBlank() }
        ?.distinct()
        .orEmpty()
      val boot = prefs.clusterApplyOnBootFlow(cluster.id).first()

      ClusterControlState(
        cluster = cluster,
        minFreqKhz = minKhz,
        maxFreqKhz = maxKhz,
        governor = gov,
        availableFreqsKhz = freqs,
        availableGovernors = govs,
        applyOnBoot = boot,
      )
    }
  }

  suspend fun loadGpu(): GpuControlState {
    val info = HardwareDetectors.detectGpu()
    if (info.type == GpuType.UNSUPPORTED) return GpuControlState(info = info)

    val availFreqPath = when (info.type) {
      GpuType.ADRENO_KGSL -> "${info.basePath}/gpu_available_frequencies"
      else -> "${info.basePath}/available_frequencies"
    }
    val availGovPath = when (info.type) {
      GpuType.ADRENO_KGSL -> "${info.basePath}/devfreq/available_governors"
      else -> "${info.basePath}/available_governors"
    }
    val paths = listOfNotNull(info.maxFreqPath, info.governorPath, availFreqPath, availGovPath)
    val batch = RootShell.readBatch(paths)

    val maxRaw = info.maxFreqPath?.let { batch[it]?.toLongOrNull() } ?: 0L
    val rawGov = info.governorPath?.let { batch[it] }.orEmpty()
    val gov = rawGov
    val freqs = batch[availFreqPath]
      ?.split(Regex("\\s+"))
      ?.mapNotNull { it.toLongOrNull() }
      ?.distinct()
      ?.sorted()
      .orEmpty()
    val govs = GpuControl.filterSelectableGovernors(
      available = batch[availGovPath]
        ?.split(Regex("\\s+"))
        ?.filter { it.isNotBlank() }
        ?.distinct()
        .orEmpty(),
      currentGov = rawGov,
    )
    val boot = prefs.gpuApplyOnBootFlow().first()

    return GpuControlState(
      info = info,
      maxFreqRaw = maxRaw,
      governor = gov,
      rawGovernor = rawGov,
      availableFreqsRaw = freqs,
      availableGovernors = govs,
      applyOnBoot = boot,
    )
  }

  suspend fun setClusterMinFreq(cluster: CpuCluster, khz: Long): Boolean {
    return RootShell.writeSysfs("${cluster.policyPath}/scaling_min_freq", khz.toString())
  }

  suspend fun setClusterMaxFreq(cluster: CpuCluster, khz: Long): Boolean {
    val lock = cluster.maxFreqKhz > 0L && khz < cluster.maxFreqKhz
    return RootShell.writeSysfs(
      "${cluster.policyPath}/scaling_max_freq",
      khz.toString(),
      lockReadOnly = lock,
    )
  }

  suspend fun setClusterGovernor(cluster: CpuCluster, governor: String): Boolean {
    return RootShell.writeSysfs(
      "${cluster.policyPath}/scaling_governor",
      governor,
      lockReadOnly = true,
    )
  }

  suspend fun loadCoreStates(clusters: List<ClusterControlState>): List<CoreOnlineState> {
    val allCores = clusters.flatMap { it.cluster.cores }.distinct().sorted()
    val paths = allCores.map { "/sys/devices/system/cpu/cpu$it/online" }
    val batch = RootShell.readBatch(paths)
    return allCores.map { core ->
      val online = if (core == 0) true else (batch["/sys/devices/system/cpu/cpu$core/online"]?.trim() ?: "1") != "0"
      CoreOnlineState(coreIndex = core, online = online)
    }
  }

  suspend fun setCoreOnline(coreIndex: Int, online: Boolean): Boolean {
    if (coreIndex == 0) return false
    return RootShell.writeSysfs(
      "/sys/devices/system/cpu/cpu$coreIndex/online",
      if (online) "1" else "0",
      lockReadOnly = !online,
    )
  }

  suspend fun setGpuMaxFreq(info: GpuInfo, rawFreq: Long): Boolean {
    return GpuControl.applyMaxFreq(info, rawFreq)
  }

  suspend fun setGpuGovernor(info: GpuInfo, governor: String): Boolean {
    return GpuControl.applyGovernor(info, governor)
  }

  suspend fun resetClusterToDefault(state: ClusterControlState): Boolean {
    val base = state.cluster.policyPath
    val defaultMax = state.availableFreqsKhz.maxOrNull() ?: state.cluster.maxFreqKhz
    val defaultMin = state.availableFreqsKhz.minOrNull() ?: 0L
    val defaultGov = listOf("sugov_ext", "schedutil", "walt", "interactive")
      .firstOrNull { it in state.availableGovernors }
      ?: state.availableGovernors.firstOrNull()

    var ok = true
    if (defaultMax > 0L) {
      ok = RootShell.writeSysfs("$base/scaling_max_freq", defaultMax.toString(), lockReadOnly = false) && ok
    }
    if (defaultMin > 0L) {
      ok = RootShell.writeSysfs("$base/scaling_min_freq", defaultMin.toString(), lockReadOnly = false) && ok
    }
    if (defaultGov != null) {
      ok = RootShell.writeSysfs("$base/scaling_governor", defaultGov, lockReadOnly = false) && ok
    }
    return ok
  }

  suspend fun resetGpuToDefault(gpu: GpuControlState): Boolean {
    if (gpu.info.type == GpuType.UNSUPPORTED) return true
    var ok = true
    val maxRaw = gpu.availableFreqsRaw.maxOrNull() ?: 0L
    if (maxRaw > 0L) {
      ok = GpuControl.applyMaxFreq(gpu.info, maxRaw) && ok
    }
    val defaultGov = if (gpu.info.type == GpuType.MALI_MTK_GED) {
      "userspace"
    } else {
      listOf("msm-adreno-tz", "simple_ondemand", "userspace")
        .firstOrNull { it in gpu.availableGovernors }
        ?: gpu.availableGovernors.firstOrNull { it != "dummy" && it != "powersave" }
    }
    if (defaultGov != null) {
      ok = setGpuGovernor(gpu.info, defaultGov) && ok
    }
    return ok
  }
}
