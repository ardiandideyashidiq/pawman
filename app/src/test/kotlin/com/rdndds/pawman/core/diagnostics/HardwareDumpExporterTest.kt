package com.rdndds.pawman.core.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HardwareDumpExporterTest {

  @Test
  fun sanitizeSegment_stripsUnsafeCharsAndLowercases() {
    assertEquals("edge-60-fusion", HardwareDumpExporter.sanitizeSegment("Edge 60/Fusion!"))
    assertEquals("mt6878_pro", HardwareDumpExporter.sanitizeSegment("MT6878_Pro"))
    assertEquals("", HardwareDumpExporter.sanitizeSegment("///   "))
  }

  @Test
  fun suggestedFileName_formatsCleanJsonName() {
    val name = HardwareDumpExporter.suggestedFileName(
      device = "Motorola Edge 60",
      nowMs = 1765000000000L,
    )
    assertTrue(name.startsWith("pawman-hw-motorola-edge-60-"))
    assertTrue(name.endsWith(".json"))
  }
}
