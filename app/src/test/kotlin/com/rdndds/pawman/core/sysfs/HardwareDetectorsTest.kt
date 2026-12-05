package com.rdndds.pawman.core.sysfs

import org.junit.Assert.assertEquals
import org.junit.Test

class HardwareDetectorsTest {
  @Test
  fun parseCpuRange_parsesContiguousRange() {
    assertEquals(listOf(0, 1, 2, 3, 4, 5, 6, 7), HardwareDetectors.parseCpuRange("0-7\n"))
  }

  @Test
  fun parseCpuRange_parsesDisjointAndSingleCores() {
    assertEquals(listOf(0, 1, 4, 6, 7), HardwareDetectors.parseCpuRange("0-1,4,6-7"))
  }

  @Test
  fun parseCpuRange_ignoresMalformedAndInvertedRanges() {
    assertEquals(emptyList<Int>(), HardwareDetectors.parseCpuRange(null))
    assertEquals(emptyList<Int>(), HardwareDetectors.parseCpuRange("   "))
    assertEquals(emptyList<Int>(), HardwareDetectors.parseCpuRange("7-0,abc"))
  }
}
