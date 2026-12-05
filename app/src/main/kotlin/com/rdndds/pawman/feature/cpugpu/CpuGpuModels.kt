package com.rdndds.pawman.feature.cpugpu

import androidx.compose.runtime.Immutable
import com.rdndds.pawman.core.sysfs.CpuCluster
import com.rdndds.pawman.core.sysfs.GpuInfo
import com.rdndds.pawman.core.sysfs.GpuType

@Immutable
data class ClusterControlState(
  val cluster: CpuCluster,
  val minFreqKhz: Long = 0L,
  val maxFreqKhz: Long = 0L,
  val governor: String = "",
  val availableFreqsKhz: List<Long> = emptyList(),
  val availableGovernors: List<String> = emptyList(),
  val applyOnBoot: Boolean = false,
)

@Immutable
data class GpuControlState(
  val info: GpuInfo = GpuInfo(GpuType.UNSUPPORTED, "", null, null, null, null, null),
  val maxFreqRaw: Long = 0L,
  val governor: String = "",
  val rawGovernor: String = "",
  val availableFreqsRaw: List<Long> = emptyList(),
  val availableGovernors: List<String> = emptyList(),
  val applyOnBoot: Boolean = false,
)

@Immutable
data class CoreOnlineState(
  val coreIndex: Int,
  val online: Boolean,
)

@Immutable
data class CpuGpuUiState(
  val isLoading: Boolean = true,
  val clusters: List<ClusterControlState> = emptyList(),
  val cores: List<CoreOnlineState> = emptyList(),
  val selectedClusterIndex: Int = 0,
  val gpu: GpuControlState = GpuControlState(),
  val statusMessage: String? = null,
)
