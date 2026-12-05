package com.rdndds.pawman.core.root

import org.junit.Assert.assertEquals
import org.junit.Test

class RootShellQuoteTest {
  @Test
  fun quote_wrapsPlainPathInSingleQuotes() {
    assertEquals("'/sys/devices/system/cpu/cpu0/online'", RootShell.quote("/sys/devices/system/cpu/cpu0/online"))
  }

  @Test
  fun quote_escapesSingleQuotesToPreventCommandInjection() {
    val malicious = "boot'; rm -rf / #"
    assertEquals("'boot'\\''; rm -rf / #'", RootShell.quote(malicious))
  }

  @Test
  fun quote_preservesCommandSubstitutionLiterallyInsideSingleQuotes() {
    val payload = "\$(id) `whoami` \"quoted\""
    assertEquals("'${payload}'", RootShell.quote(payload))
  }

  @Test
  fun quote_handlesEmptyString() {
    assertEquals("''", RootShell.quote(""))
  }
}
