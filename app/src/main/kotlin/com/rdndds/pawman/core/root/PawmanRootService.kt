package com.rdndds.pawman.core.root

import android.content.Intent
import android.os.IBinder
import android.system.Os
import com.topjohnwu.superuser.ipc.RootService
import java.io.File

/**
 * Runs as uid=0 in a dedicated root process via libsu:service Binder IPC.
 * Reads/writes sysfs and procfs directly with File + Os.chmod (zero fork+exec).
 */
class PawmanRootService : RootService() {
  private val binder = object : IRootFsService.Stub() {
    override fun readFile(path: String): String? = runCatching {
      File(path).readText().trim().takeIf { it.isNotEmpty() }
    }.getOrNull()

    override fun readBatch(paths: Array<out String>): Array<String?> {
      return Array(paths.size) { i ->
        runCatching {
          File(paths[i]).readText().trim().takeIf { it.isNotEmpty() }
        }.getOrNull()
      }
    }

    override fun writeSysfs(path: String, value: String, lockReadOnly: Boolean): Boolean {
      return runCatching {
        runCatching { Os.chmod(path, 0b110_110_110) } // 0666
        File(path).writeText(value)
        val finalMode = if (lockReadOnly) 0b100_100_100 else 0b110_100_100 // 0444 or 0644
        runCatching { Os.chmod(path, finalMode) }
        true
      }.getOrDefault(false)
    }

    override fun readThermalZones(): Array<String> {
      val dir = File("/sys/class/thermal")
      val zones = dir.listFiles { f -> f.name.startsWith("thermal_zone") }
        ?.sortedBy { it.name.removePrefix("thermal_zone").toIntOrNull() ?: Int.MAX_VALUE }
        ?: return emptyArray()
      val out = ArrayList<String>(zones.size)
      for (z in zones) {
        val type = runCatching { File(z, "type").readText().trim() }.getOrNull()
        val temp = runCatching { File(z, "temp").readText().trim() }.getOrNull()
        val tempNum = temp?.toLongOrNull()
        if (!type.isNullOrEmpty() && tempNum != null && tempNum != 0L && tempNum > -200_000L) {
          out.add("$type|$temp")
        }
      }
      return out.toTypedArray()
    }
  }

  override fun onBind(intent: Intent): IBinder = binder
}
