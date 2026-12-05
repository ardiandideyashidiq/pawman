package com.rdndds.pawman.feature.flasher

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KernelFeedParsingTest {
  private val json = Json { ignoreUnknownKeys = true }

  @Test
  fun decode_parsesFkmSchemaAndIgnoresUnknownKeys() {
    val raw = """
      {
        "kernel": {
          "name": "PawKernel",
          "version": "r42",
          "link": "https://example.com/pawkernel-r42.zip",
          "sha1": "deadbeef0123456789",
          "changelog_url": "https://example.com/changelog.txt"
        },
        "support": { "link": "https://example.com/forum" }
      }
    """.trimIndent()

    val parsed = json.decodeFromString<KernelFeedRoot>(raw)
    assertEquals("PawKernel", parsed.kernel?.name)
    assertEquals("r42", parsed.kernel?.version)
    assertEquals("https://example.com/pawkernel-r42.zip", parsed.kernel?.link)
    assertEquals("deadbeef0123456789", parsed.kernel?.sha1)
  }

  @Test
  fun decode_handlesMissingKernelObjectGracefully() {
    val parsed = json.decodeFromString<KernelFeedRoot>("{}")
    assertNull(parsed.kernel)
  }

  @Test
  fun formatReadableFlashLog_preservesIndentationAndOmitsEmptyUiPrint() {
    val raw = listOf(
      "ui_print   ____            _  __",
      "ui_print ",
      "ui_print   AnyKernel3 ready",
      "ui_print",
      "Using BusyBox: /data/adb/magisk/busybox",
    )
    val expected = "  ____            _  __\n  AnyKernel3 ready\nUsing BusyBox: /data/adb/magisk/busybox"
    assertEquals(expected, formatReadableFlashLog(raw))
  }
}
