package com.rdndds.pawman.feature.monitor

import org.junit.Assert.assertEquals
import org.junit.Test

class MonitorModelsTest {
  @Test
  fun cpuCoreUtilization_clampsAndHandlesOfflineOrZeroMax() {
    assertEquals(0.5f, CpuCoreSnapshot(0, online = true, curFreqMhz = 1500, maxFreqMhz = 3000, governor = "schedutil").utilization, 0.001f)
    assertEquals(1.0f, CpuCoreSnapshot(0, online = true, curFreqMhz = 3500, maxFreqMhz = 3000, governor = "schedutil").utilization, 0.001f)
    assertEquals(0.0f, CpuCoreSnapshot(1, online = false, curFreqMhz = 1500, maxFreqMhz = 3000, governor = "offline").utilization, 0.001f)
    assertEquals(0.0f, CpuCoreSnapshot(2, online = true, curFreqMhz = 1000, maxFreqMhz = 0, governor = "—").utilization, 0.001f)
  }

  @Test
  fun memoryTelemetry_computesRatiosAndGuardsZeroTotals() {
    val mem = MemoryTelemetry(
      ramUsedMb = 4096,
      ramTotalMb = 8192,
      ramAvailableMb = 4096,
      zramActive = true,
      zramUsedMb = 1024,
      zramTotalMb = 4096,
    )
    assertEquals(0.5f, mem.ramRatio, 0.001f)
    assertEquals(0.25f, mem.zramRatio, 0.001f)

    val empty = MemoryTelemetry()
    assertEquals(0f, empty.ramRatio, 0.001f)
    assertEquals(0f, empty.zramRatio, 0.001f)
  }
}
