package com.rdndds.pawman.core.root

import com.topjohnwu.superuser.CallbackList
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class CommandResult(
  val isSuccess: Boolean,
  val code: Int,
  val out: List<String>,
  val err: List<String>,
)

/**
 * Coroutine-friendly wrapper over libsu's main root shell.
 * Escapes all shell arguments and preserves write exit codes even when locking 0444.
 */
object RootShell {
  private const val MARKER = "---PAWMAN_MARKER---"

  @Volatile
  private var rootFsService: IRootFsService? = null

  val isServiceBound: Boolean
    get() = rootFsService != null

  fun attachRootService(service: IRootFsService?) {
    rootFsService = service
  }

  fun quote(arg: String): String = "'${arg.replace("'", "'\\''")}'"

  suspend fun exec(vararg commands: String): CommandResult = withContext(Dispatchers.IO) {
    val result = Shell.cmd(*commands).exec()
    CommandResult(
      isSuccess = result.isSuccess,
      code = result.code,
      out = result.out,
      err = result.err,
    )
  }

  suspend fun execStreaming(
    vararg commands: String,
    onLine: (String) -> Unit,
  ): CommandResult = withContext(Dispatchers.IO) {
    val callback = object : CallbackList<String>() {
      override fun onAddElement(e: String) {
        onLine(e)
      }
    }
    val result = Shell.cmd(*commands).to(callback, callback).exec()
    CommandResult(
      isSuccess = result.isSuccess,
      code = result.code,
      out = result.out,
      err = result.err,
    )
  }

  suspend fun readFile(path: String): String? = withContext(Dispatchers.IO) {
    rootFsService?.let { svc ->
      runCatching { return@withContext svc.readFile(path) }
    }
    val qPath = quote(path)
    val res = Shell.cmd("cat $qPath 2>/dev/null").exec()
    if (res.isSuccess) res.out.joinToString("\n").trim().takeIf { it.isNotEmpty() } else null
  }

  suspend fun readBatch(paths: List<String>): Map<String, String?> = withContext(Dispatchers.IO) {
    if (paths.isEmpty()) return@withContext emptyMap()
    rootFsService?.let { svc ->
      runCatching {
        val values = svc.readBatch(paths.toTypedArray())
        val map = LinkedHashMap<String, String?>(paths.size)
        for (i in paths.indices) {
          map[paths[i]] = values.getOrNull(i)
        }
        return@withContext map
      }
    }
    val script = buildString {
      paths.forEachIndexed { idx, p ->
        if (idx > 0) append("; ")
        append("cat ").append(quote(p)).append(" 2>/dev/null; echo '").append(MARKER).append("'")
      }
    }
    val res = Shell.cmd(script).exec()
    val result = LinkedHashMap<String, String?>(paths.size)
    var currentIdx = 0
    val buf = StringBuilder()
    for (line in res.out) {
      if (line == MARKER) {
        if (currentIdx < paths.size) {
          val value = buf.toString().trim().takeIf { it.isNotEmpty() }
          result[paths[currentIdx]] = value
        }
        buf.clear()
        currentIdx++
      } else {
        if (buf.isNotEmpty()) buf.append('\n')
        buf.append(line)
      }
    }
    while (currentIdx < paths.size) {
      result.putIfAbsent(paths[currentIdx], null)
      currentIdx++
    }
    result
  }

  suspend fun writeSysfs(path: String, value: String, lockReadOnly: Boolean = false): Boolean =
    withContext(Dispatchers.IO) {
      rootFsService?.let { svc ->
        runCatching { return@withContext svc.writeSysfs(path, value, lockReadOnly) }
      }
      val qPath = quote(path)
      val qVal = quote(value)
      val finalMode = if (lockReadOnly) "0444" else "0644"
      val cmd = "chmod 0666 $qPath 2>/dev/null; echo $qVal > $qPath; rc=\$?; chmod $finalMode $qPath 2>/dev/null; (exit \$rc)"
      Shell.cmd(cmd).exec().isSuccess
    }

  suspend fun readThermalZones(): List<String> = withContext(Dispatchers.IO) {
    rootFsService?.let { svc ->
      runCatching { return@withContext svc.readThermalZones().toList() }
    }
    val res = Shell.cmd(
      "for z in /sys/class/thermal/thermal_zone*; do " +
        "t=\$(cat \"\$z/type\" 2>/dev/null); v=\$(cat \"\$z/temp\" 2>/dev/null); " +
        "[ -n \"\$t\" ] && [ -n \"\$v\" ] && echo \"\$t|\$v\"; done | head -n 20",
    ).exec()
    res.out
  }
}
