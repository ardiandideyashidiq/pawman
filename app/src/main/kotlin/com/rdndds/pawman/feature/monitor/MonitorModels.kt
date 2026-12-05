package com.rdndds.pawman.feature.monitor

import androidx.compose.runtime.Immutable
import com.rdndds.pawman.core.sysfs.GpuType

enum class MonitorSection(val label: String) {
  COMPUTE("Compute"),
  POWER("Power"),
  SYSTEM("System"),
}

@Immutable
data class ThermalZoneSnapshot(
  val name: String,
  val tempC: Float,
)

@Immutable
data class IoTelemetry(
  val readKbPerSec: Long = 0L,
  val writeKbPerSec: Long = 0L,
)

@Immutable
data class TopProcessSnapshot(
  val pid: String,
  val cpuPercent: String,
  val command: String,
)

@Immutable
data class CpuCoreSnapshot(
  val coreIndex: Int,
  val online: Boolean,
  val curFreqMhz: Int,
  val maxFreqMhz: Int,
  val governor: String,
) {
  val utilization: Float
    get() = if (!online || maxFreqMhz <= 0) 0f else (curFreqMhz.toFloat() / maxFreqMhz).coerceIn(0f, 1f)
}

@Immutable
data class CpuTelemetry(
  val totalLoadPercent: Int = 0,
  val cores: List<CpuCoreSnapshot> = emptyList(),
  val loadHistory: List<Float> = emptyList(),
)

@Immutable
data class GpuTelemetry(
  val type: GpuType = GpuType.UNSUPPORTED,
  val curFreqMhz: Int = 0,
  val maxFreqMhz: Int = 0,
  val busyPercent: Int = 0,
  val governor: String = "",
  val loadHistory: List<Float> = emptyList(),
)

@Immutable
data class MemoryTelemetry(
  val ramUsedMb: Long = 0L,
  val ramTotalMb: Long = 0L,
  val ramAvailableMb: Long = 0L,
  val zramActive: Boolean = false,
  val zramUsedMb: Long = 0L,
  val zramTotalMb: Long = 0L,
  val ramHistory: List<Float> = emptyList(),
) {
  val ramRatio: Float
    get() = if (ramTotalMb <= 0L) 0f else (ramUsedMb.toFloat() / ramTotalMb).coerceIn(0f, 1f)
  val zramRatio: Float
    get() = if (zramTotalMb <= 0L) 0f else (zramUsedMb.toFloat() / zramTotalMb).coerceIn(0f, 1f)
}

@Immutable
data class BatteryTelemetry(
  val levelPercent: Int = 0,
  val temperatureC: Float = 0f,
  val voltageMv: Int = 0,
  val currentMa: Int = 0,
  val isCharging: Boolean = false,
  val statusLabel: String = "Unknown",
  val currentHistory: List<Float> = emptyList(),
)

@Immutable
data class SystemTelemetry(
  val kernelVersion: String = "",
  val loadAverage: String = "",
  val load1m: String = "—",
  val load5m: String = "—",
  val load15m: String = "—",
  val loadHistory: List<Float> = emptyList(),
  val uptimeMs: Long = 0L,
  val deepSleepMs: Long = 0L,
  val entropyAvail: Int = 0,
  val wireGuardVersion: String? = null,
)

@Immutable
data class MonitorUiState(
  val selectedSection: MonitorSection = MonitorSection.COMPUTE,
  val cpu: CpuTelemetry = CpuTelemetry(),
  val gpu: GpuTelemetry = GpuTelemetry(),
  val memory: MemoryTelemetry = MemoryTelemetry(),
  val battery: BatteryTelemetry = BatteryTelemetry(),
  val system: SystemTelemetry = SystemTelemetry(),
  val thermalZones: List<ThermalZoneSnapshot> = emptyList(),
  val io: IoTelemetry = IoTelemetry(),
  val topProcesses: List<TopProcessSnapshot> = emptyList(),
  val isPolling: Boolean = false,
)
