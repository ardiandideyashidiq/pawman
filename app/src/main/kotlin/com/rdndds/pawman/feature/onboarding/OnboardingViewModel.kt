package com.rdndds.pawman.feature.onboarding

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.os.Build
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rdndds.pawman.PawmanApp
import com.rdndds.pawman.RootStatus
import com.rdndds.pawman.core.root.RootShell
import com.rdndds.pawman.core.sysfs.GpuType
import com.rdndds.pawman.core.sysfs.HardwareDetectors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Immutable
data class DeviceSpecItem(
  val id: String,
  val label: String,
  val value: String,
  val detail: String,
)

@Immutable
data class OnboardingUiState(
  val isScanning: Boolean = false,
  val hasScanned: Boolean = false,
  val deviceName: String = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}",
  val specs: List<DeviceSpecItem> = emptyList(),
)

class OnboardingViewModel(application: Application) : AndroidViewModel(application) {
  private val _uiState = MutableStateFlow(OnboardingUiState())
  val uiState: StateFlow<OnboardingUiState> = _uiState.asStateFlow()

  fun requestRoot() {
    PawmanApp.requestRoot()
  }

  fun scanDevice(force: Boolean = false) {
    val current = _uiState.value
    if (current.isScanning || (current.hasScanned && !force)) return

    viewModelScope.launch(Dispatchers.IO) {
      _uiState.update { it.copy(isScanning = true) }

      val app = getApplication<Application>()
      val clusters = runCatching { HardwareDetectors.detectCpuClusters(forceRefresh = force) }.getOrDefault(emptyList())
      val gpu = runCatching { HardwareDetectors.detectGpu(forceRefresh = force) }.getOrNull()

      val totalCores = clusters.sumOf { it.cores.size }.takeIf { it > 0 }
        ?: Runtime.getRuntime().availableProcessors()
      val peakMhz = clusters.maxOfOrNull { it.maxFreqKhz / 1000L } ?: 0L
      val cpuValue = if (clusters.isNotEmpty()) {
        "$totalCores cores · ${clusters.size} clusters"
      } else {
        "$totalCores cores"
      }
      val cpuDetail = if (peakMhz > 0L) "Peak ${peakMhz} MHz" else Build.SUPPORTED_ABIS.firstOrNull().orEmpty()

      val socName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && Build.SOC_MODEL.isNotBlank()) {
        Build.SOC_MODEL
      } else {
        Build.HARDWARE.uppercase()
      }

      val gpuValue = when (gpu?.type) {
        GpuType.ADRENO_KGSL -> "Adreno (KGSL)"
        GpuType.MALI_MTK_GED -> "Mali (MTK GED)"
        GpuType.DEVFREQ -> "Devfreq GPU"
        GpuType.KIRIN -> "Kirin GPU"
        GpuType.UNSUPPORTED, null -> "Standard GPU"
      }

      val kernelRaw = System.getProperty("os.version").orEmpty().ifBlank { "Linux" }
      val kernelShort = kernelRaw.substringBefore("-")

      val am = app.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
      val memInfo = ActivityManager.MemoryInfo()
      am?.getMemoryInfo(memInfo)
      val totalRamGb = if (memInfo.totalMem > 0L) {
        val gb = memInfo.totalMem / (1024.0 * 1024.0 * 1024.0)
        "${(gb * 10.0).roundToInt() / 10.0} GB"
      } else {
        "Unknown"
      }

      val selinux = if (PawmanApp.rootStatus.value == RootStatus.GRANTED) {
        runCatching { RootShell.exec("getenforce").out.firstOrNull()?.trim() }
          .getOrNull()
          ?.takeIf { it.isNotBlank() }
          ?: "Enforcing"
      } else {
        "Read-Only"
      }

      val specs = listOf(
        DeviceSpecItem("soc", "SoC / Platform", socName, "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"),
        DeviceSpecItem("cpu", "CPU Topology", cpuValue, cpuDetail),
        DeviceSpecItem("gpu", "Graphics", gpuValue, if (gpu?.governorPath != null) "Governor tunable" else "Telemetry"),
        DeviceSpecItem("kernel", "Kernel", kernelShort, kernelRaw.take(28)),
        DeviceSpecItem("ram", "Memory", totalRamGb, "System RAM"),
        DeviceSpecItem("security", "SELinux", selinux, if (PawmanApp.rootStatus.value == RootStatus.GRANTED) "Root active" else "Limited access"),
      )

      _uiState.update {
        it.copy(
          isScanning = false,
          hasScanned = true,
          specs = specs,
        )
      }
    }
  }
}
