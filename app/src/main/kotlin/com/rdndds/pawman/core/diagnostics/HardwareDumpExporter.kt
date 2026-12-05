package com.rdndds.pawman.core.diagnostics

import android.os.Build
import com.rdndds.pawman.core.root.RootShell
import com.rdndds.pawman.core.sysfs.HardwareDetectors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Collects a read-only, PII-free snapshot of kernel hardware nodes (CPU, GPU,
 * thermal zones, power supply, partitions, and Pawman's current detection)
 * as pretty-printed JSON so developers can add support for new devices.
 */
object HardwareDumpExporter {

  private const val MAX_FILE_CHARS = 8192

  fun suggestedFileName(
    device: String = Build.DEVICE ?: "device",
    nowMs: Long = System.currentTimeMillis(),
  ): String {
    val cleanDevice = sanitizeSegment(device).ifBlank { "device" }
    val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date(nowMs))
    return "pawman-hw-$cleanDevice-$stamp.json"
  }

  internal fun sanitizeSegment(raw: String): String =
    raw.lowercase(Locale.US)
      .replace(Regex("[^a-z0-9._-]+"), "-")
      .trim('-')
      .take(32)

  suspend fun collectJson(): String = withContext(Dispatchers.IO) {
    val root = JSONObject()
    root.put("schemaVersion", 1)
    root.put(
      "exportedAt",
      SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).format(Date()),
    )

    root.put("device", collectDeviceInfo())
    root.put("pawmanDetection", collectPawmanDetection())
    root.put("cpu", collectCpu())
    root.put("gpu", collectGpu())
    root.put("thermalZones", collectThermalZones())
    root.put("powerSupply", collectPowerSupply())
    root.put("storage", collectStorage())

    root.toString(2)
  }

  private suspend fun collectDeviceInfo(): JSONObject {
    val obj = JSONObject()
    obj.put("manufacturer", Build.MANUFACTURER)
    obj.put("model", Build.MODEL)
    obj.put("device", Build.DEVICE)
    obj.put("hardware", Build.HARDWARE)
    obj.put("board", Build.BOARD)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      obj.put("socModel", Build.SOC_MODEL)
      obj.put("socManufacturer", Build.SOC_MANUFACTURER)
    }
    obj.put("sdkInt", Build.VERSION.SDK_INT)
    obj.put("release", Build.VERSION.RELEASE)
    obj.put("abis", JSONArray(Build.SUPPORTED_ABIS.toList()))
    obj.put("rootServiceBound", RootShell.isServiceBound)

    val props = RootShell.exec(
      "echo \"platform=$(getprop ro.board.platform)\"; " +
        "echo \"slot=$(getprop ro.boot.slot_suffix)\"; " +
        "echo \"selinux=$(getenforce 2>/dev/null)\"; " +
        "echo \"kernel=$(uname -a 2>/dev/null)\"",
    ).out
    props.forEach { line ->
      val idx = line.indexOf('=')
      if (idx > 0) {
        obj.put(line.substring(0, idx), line.substring(idx + 1).trim())
      }
    }
    return obj
  }

  private suspend fun collectPawmanDetection(): JSONObject {
    val obj = JSONObject()
    val clusters = HardwareDetectors.detectCpuClusters()
    val clusterArr = JSONArray()
    clusters.forEach { c ->
      clusterArr.put(
        JSONObject()
          .put("id", c.id)
          .put("name", c.name)
          .put("policyPath", c.policyPath)
          .put("cores", JSONArray(c.cores))
          .put("maxFreqKhz", c.maxFreqKhz),
      )
    }
    obj.put("cpuClusters", clusterArr)

    val gpu = HardwareDetectors.detectGpu()
    obj.put(
      "gpu",
      JSONObject()
        .put("type", gpu.type.name)
        .put("basePath", gpu.basePath)
        .put("curFreqPath", gpu.curFreqPath)
        .put("maxFreqPath", gpu.maxFreqPath)
        .put("minFreqPath", gpu.minFreqPath)
        .put("governorPath", gpu.governorPath)
        .put("busyPath", gpu.busyPath),
    )

    val parts = HardwareDetectors.detectPartitions()
    val partArr = JSONArray()
    parts.forEach { p ->
      partArr.put(
        JSONObject()
          .put("name", p.name)
          .put("blockDevice", p.blockDevice)
          .put("slotSuffix", p.slotSuffix),
      )
    }
    obj.put("partitions", partArr)
    return obj
  }

  private suspend fun collectCpu(): JSONObject {
    val obj = JSONObject()
    val topReads = RootShell.readBatch(
      listOf(
        "/sys/devices/system/cpu/present",
        "/sys/devices/system/cpu/possible",
        "/sys/devices/system/cpu/online",
      ),
    )
    obj.put("present", topReads["/sys/devices/system/cpu/present"].orEmpty())
    obj.put("possible", topReads["/sys/devices/system/cpu/possible"].orEmpty())
    obj.put("online", topReads["/sys/devices/system/cpu/online"].orEmpty())

    val policyDirs = RootShell.exec("ls -d /sys/devices/system/cpu/cpufreq/policy* 2>/dev/null | sort -V").out
      .filter { it.isNotBlank() }
    val policiesArr = JSONArray()
    val keys = listOf(
      "related_cpus",
      "affected_cpus",
      "cpuinfo_min_freq",
      "cpuinfo_max_freq",
      "scaling_min_freq",
      "scaling_max_freq",
      "scaling_cur_freq",
      "scaling_available_frequencies",
      "scaling_governor",
      "scaling_available_governors",
    )
    for (dir in policyDirs) {
      val reads = RootShell.readBatch(keys.map { "$dir/$it" })
      val pObj = JSONObject().put("path", dir)
      keys.forEach { k ->
        reads["$dir/$k"]?.let { pObj.put(k, it.take(MAX_FILE_CHARS)) }
      }
      val entries = RootShell.exec("ls ${RootShell.quote(dir)} 2>/dev/null").out
      pObj.put("entries", JSONArray(entries))
      policiesArr.put(pObj)
    }
    obj.put("policies", policiesArr)
    return obj
  }

  private suspend fun collectGpu(): JSONObject {
    val obj = JSONObject()

    // 1. All devfreq nodes
    val devfreqDirs = RootShell.exec("ls -d /sys/class/devfreq/* 2>/dev/null").out
      .filter { it.isNotBlank() }
    val devfreqArr = JSONArray()
    val dfKeys = listOf(
      "governor",
      "available_governors",
      "cur_freq",
      "target_freq",
      "min_freq",
      "max_freq",
      "available_frequencies",
      "userspace/set_freq",
    )
    for (dir in devfreqDirs) {
      val reads = RootShell.readBatch(dfKeys.map { "$dir/$it" })
      val dObj = JSONObject().put("path", dir)
      dfKeys.forEach { k ->
        reads["$dir/$k"]?.let { dObj.put(k, it.take(MAX_FILE_CHARS)) }
      }
      devfreqArr.put(dObj)
    }
    obj.put("devfreq", devfreqArr)

    // 2. Adreno KGSL
    val kgslKeys = listOf(
      "gpu_available_frequencies",
      "max_gpuclk",
      "gpuclk",
      "gpu_busy_percentage",
      "gpu_model",
      "devfreq/governor",
      "devfreq/available_governors",
      "devfreq/min_freq",
      "devfreq/max_freq",
    )
    val kgslReads = RootShell.readBatch(kgslKeys.map { "/sys/class/kgsl/kgsl-3d0/$it" })
    if (kgslReads.isNotEmpty()) {
      val kgslObj = JSONObject()
      kgslKeys.forEach { k ->
        kgslReads["/sys/class/kgsl/kgsl-3d0/$k"]?.let { kgslObj.put(k, it.take(MAX_FILE_CHARS)) }
      }
      obj.put("kgsl", kgslObj)
    }

    // 3. MediaTek gpufreqv2 & GED
    val mtkPaths = listOf(
      "/proc/gpufreqv2/gpufreq_status",
      "/proc/gpufreqv2/gpu_working_opp_table",
      "/sys/module/ged/parameters/gpu_dvfs_enable",
      "/sys/module/ged/parameters/gpu_loading",
      "/sys/module/ged/parameters/gpu_cust_upbound_freq",
      "/sys/module/ged/parameters/gpu_cust_boost_freq",
      "/sys/module/ged/parameters/gpu_bottom_freq",
    )
    val mtkReads = RootShell.readBatch(mtkPaths)
    if (mtkReads.isNotEmpty()) {
      val mtkObj = JSONObject()
      mtkPaths.forEach { p ->
        mtkReads[p]?.let { mtkObj.put(p, it.take(MAX_FILE_CHARS)) }
      }
      obj.put("mtkGed", mtkObj)
    }

    // 4. Generic /sys/kernel/gpu
    val kernelGpuEntries = RootShell.exec("ls /sys/kernel/gpu 2>/dev/null").out
      .filter { it.isNotBlank() }
    if (kernelGpuEntries.isNotEmpty()) {
      val kgObj = JSONObject()
      val kgReads = RootShell.readBatch(kernelGpuEntries.take(20).map { "/sys/kernel/gpu/$it" })
      kgReads.forEach { (k, v) -> v?.let { kgObj.put(k.substringAfterLast('/'), it.take(MAX_FILE_CHARS)) } }
      obj.put("kernelGpu", kgObj)
    }

    return obj
  }

  private suspend fun collectThermalZones(): JSONArray {
    val arr = JSONArray()
    val lines = RootShell.exec(
      "for z in /sys/class/thermal/thermal_zone*; do " +
        "name=$(basename \"\$z\"); " +
        "t=$(cat \"\$z/type\" 2>/dev/null); " +
        "v=$(cat \"\$z/temp\" 2>/dev/null); " +
        "m=$(cat \"\$z/mode\" 2>/dev/null); " +
        "echo \"\$name|\$t|\$v|\$m\"; " +
        "done",
    ).out
    lines.sortedBy { it.substringBefore('|').removePrefix("thermal_zone").toIntOrNull() ?: Int.MAX_VALUE }
      .forEach { line ->
        val parts = line.split('|')
        if (parts.size >= 3 && parts[0].startsWith("thermal_zone")) {
          arr.put(
            JSONObject()
              .put("zone", parts[0])
              .put("type", parts[1])
              .put("tempRaw", parts[2])
              .put("mode", parts.getOrElse(3) { "" }),
          )
        }
      }
    return arr
  }

  private suspend fun collectPowerSupply(): JSONArray {
    val arr = JSONArray()
    val dirs = RootShell.exec("ls -d /sys/class/power_supply/* 2>/dev/null").out
      .filter { it.isNotBlank() }
    val keys = listOf(
      "type",
      "status",
      "capacity",
      "voltage_now",
      "current_now",
      "temp",
      "charge_full",
      "charge_full_design",
      "input_suspend",
      "charging_enabled",
    )
    for (dir in dirs) {
      val reads = RootShell.readBatch(keys.map { "$dir/$it" })
      val pObj = JSONObject().put("name", dir.substringAfterLast('/'))
      keys.forEach { k ->
        reads["$dir/$k"]?.let { pObj.put(k, it.take(MAX_FILE_CHARS)) }
      }
      arr.put(pObj)
    }
    return arr
  }

  private suspend fun collectStorage(): JSONObject {
    val obj = JSONObject()
    val byName = RootShell.exec("ls -1 /dev/block/by-name 2>/dev/null | sort").out
      .filter { it.isNotBlank() }
    obj.put("byNamePartitions", JSONArray(byName))

    val diskstats = RootShell.readFile("/proc/diskstats")
      ?.lines()
      ?.filter { line ->
        val cols = line.trim().split(Regex("\\s+"))
        cols.size >= 14 && Regex("^(sd[a-z]+|mmcblk\\d+|nvme\\d+n\\d+)$").matches(cols[2])
      }
      .orEmpty()
    obj.put("physicalDiskstats", JSONArray(diskstats))
    return obj
  }
}
