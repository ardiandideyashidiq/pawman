package com.rdndds.pawman.core.sysfs

import org.junit.Assert.assertEquals
import org.junit.Test

class GpuControlTest {
  @Test
  fun filterSelectableGovernors_removesDummyAndApuGovernors() {
    val raw = listOf(
      "dummy",
      "apupassive-pe",
      "apuconstrain",
      "apuuser",
      "apupassive",
      "userspace",
      "powersave",
      "performance",
      "simple_ondemand",
    )
    val filtered = GpuControl.filterSelectableGovernors(raw, currentGov = "userspace")
    assertEquals(listOf("userspace", "powersave", "performance", "simple_ondemand"), filtered)
  }

  @Test
  fun filterSelectableGovernors_preservesCurrentGovEvenIfDummy() {
    val raw = listOf("dummy", "userspace", "powersave")
    val filtered = GpuControl.filterSelectableGovernors(raw, currentGov = "dummy")
    assertEquals(listOf("dummy", "userspace", "powersave"), filtered)
  }

  @Test
  fun toKhz_convertsHzAndPreservesKhz() {
    assertEquals(1_300_000L, GpuControl.toKhz(1_300_000_000L))
    assertEquals(265_000L, GpuControl.toKhz(265_000_000L))
    assertEquals(1_300_000L, GpuControl.toKhz(1_300_000L))
  }
}
