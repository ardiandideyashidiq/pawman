package com.rdndds.pawman.feature.monitor

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.SystemClock
import com.rdndds.pawman.core.root.RootShell
import com.rdndds.pawman.core.sysfs.GpuInfo
import com.rdndds.pawman.core.sysfs.GpuType
import com.rdndds.pawman.core.sysfs.HardwareDetectors
import kotlin.math.abs

class MonitorRepository(private val context: Context) {
  private val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
  private val batteryManager = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
  private val batteryIntentFilter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
  private var prevCpuTotal = 0L
  private var prevCpuIdle = 0L
  private var cachedGpuInfo: GpuInfo? = null

  suspend fun sampleCpu(previousHistory: List<Float>): CpuTelemetry {
    val coreIndices = HardwareDetectors.detectCpuClusters()
      .flatMap { it.cores }
      .distinct()
      .sorted()
      .ifEmpty { (0 until Runtime.getRuntime().availableProcessors().coerceAtLeast(1)).toList() }
    val paths = mutableListOf("/proc/stat")
    for (i in coreIndices) {
      paths.add("/sys/devices/system/cpu/cpu$i/online")
      paths.add("/sys/devices/system/cpu/cpu$i/cpufreq/scaling_cur_freq")
      paths.add("/sys/devices/system/cpu/cpu$i/cpufreq/scaling_max_freq")
      paths.add("/sys/devices/system/cpu/cpu$i/cpufreq/scaling_governor")
    }
    val batch = RootShell.readBatch(paths)
    val loadPct = computeCpuLoad(batch["/proc/stat"])

    val cores = coreIndices.map { i ->
      val online = (batch["/sys/devices/system/cpu/cpu$i/online"]?.trim() ?: "1") != "0"
      val curKhz = batch["/sys/devices/system/cpu/cpu$i/cpufreq/scaling_cur_freq"]?.toLongOrNull() ?: 0L
      val maxKhz = batch["/sys/devices/system/cpu/cpu$i/cpufreq/scaling_max_freq"]?.toLongOrNull() ?: 0L
      val gov = batch["/sys/devices/system/cpu/cpu$i/cpufreq/scaling_governor"].orEmpty()
      CpuCoreSnapshot(
        coreIndex = i,
        online = online,
        curFreqMhz = (curKhz / 1000L).toInt(),
        maxFreqMhz = (maxKhz / 1000L).toInt(),
        governor = gov.ifEmpty { if (online) "—" else "offline" },
      )
    }

    val updatedHistory = (previousHistory + (loadPct / 100f)).takeLast(30)
    return CpuTelemetry(
      totalLoadPercent = loadPct,
      cores = cores,
      loadHistory = updatedHistory,
    )
  }

  private fun computeCpuLoad(procStat: String?): Int {
    val firstLine = procStat?.lineSequence()?.firstOrNull { it.startsWith("cpu ") } ?: return 0
    val parts = firstLine.trim().split(Regex("\\s+")).drop(1).mapNotNull { it.toLongOrNull() }
    if (parts.size < 4) return 0
    val idle = parts[3] + (parts.getOrNull(4) ?: 0L)
    val total = parts.sum()
    val deltaTotal = total - prevCpuTotal
    val deltaIdle = idle - prevCpuIdle
    prevCpuTotal = total
    prevCpuIdle = idle
    if (deltaTotal <= 0L) return 0
    return (((deltaTotal - deltaIdle) * 100L) / deltaTotal).toInt().coerceIn(0, 100)
  }

  suspend fun sampleGpu(previousHistory: List<Float>): GpuTelemetry {
    val info = cachedGpuInfo ?: HardwareDetectors.detectGpu().also { cachedGpuInfo = it }
    if (info.type == GpuType.UNSUPPORTED) return GpuTelemetry(type = GpuType.UNSUPPORTED)

    val paths = listOfNotNull(info.curFreqPath, info.maxFreqPath, info.governorPath, info.busyPath)
    val batch = RootShell.readBatch(paths)

    val rawCur = info.curFreqPath?.let { batch[it]?.toLongOrNull() } ?: 0L
    val rawMax = info.maxFreqPath?.let { batch[it]?.toLongOrNull() } ?: 0L
    val curMhz = normalizeFreqToMhz(rawCur)
    val maxMhz = normalizeFreqToMhz(rawMax)
    val rawGov = info.governorPath?.let { batch[it] }.orEmpty()
    val gov = rawGov.ifEmpty { "—" }
    val busyPct = parseGpuBusy(info.busyPath?.let { batch[it] })
    val historySample = if (busyPct > 0) busyPct / 100f
      else if (maxMhz > 0) (curMhz.toFloat() / maxMhz).coerceIn(0f, 1f) else 0f

    return GpuTelemetry(
      type = info.type,
      curFreqMhz = curMhz,
      maxFreqMhz = maxMhz,
      busyPercent = busyPct,
      governor = gov,
      loadHistory = (previousHistory + historySample).takeLast(30),
    )
  }

  private fun normalizeFreqToMhz(raw: Long): Int = when {
    raw > 1_000_000L -> (raw / 1_000_000L).toInt() // Hz -> MHz
    raw > 10_000L -> (raw / 1_000L).toInt()        // kHz -> MHz
    else -> raw.toInt()
  }

  private fun parseGpuBusy(raw: String?): Int {
    if (raw.isNullOrBlank()) return 0
    val parts = raw.trim().split(Regex("\\s+")).mapNotNull { it.toLongOrNull() }
    if (parts.size >= 2 && parts[1] > 0L) {
      return ((parts[0] * 100L) / parts[1]).toInt().coerceIn(0, 100)
    }
    if (parts.size == 1) {
      return parts[0].toInt().coerceIn(0, 100)
    }
    return 0
  }

  suspend fun sampleMemory(previousHistory: List<Float>): MemoryTelemetry {
    val memInfo = ActivityManager.MemoryInfo()
    activityManager.getMemoryInfo(memInfo)
    val totalMb = memInfo.totalMem / (1024L * 1024L)
    val availMb = memInfo.availMem / (1024L * 1024L)
    val usedMb = (totalMb - availMb).coerceAtLeast(0L)

    val freeRes = RootShell.exec("free -m 2>/dev/null")
    var zramTotal = 0L
    var zramUsed = 0L
    val swapLine = freeRes.out.firstOrNull { it.trimStart().startsWith("Swap:", ignoreCase = true) }
    if (swapLine != null) {
      val cols = swapLine.trim().split(Regex("\\s+"))
      zramTotal = cols.getOrNull(1)?.toLongOrNull() ?: 0L
      zramUsed = cols.getOrNull(2)?.toLongOrNull() ?: 0L
    }
    val ratio = if (totalMb > 0L) (usedMb.toFloat() / totalMb).coerceIn(0f, 1f) else 0f

    return MemoryTelemetry(
      ramUsedMb = usedMb,
      ramTotalMb = totalMb,
      ramAvailableMb = availMb,
      zramActive = zramTotal > 0L,
      zramUsedMb = zramUsed,
      zramTotalMb = zramTotal,
      ramHistory = (previousHistory + ratio).takeLast(30),
    )
  }

  fun sampleBattery(previousHistory: List<Float>): BatteryTelemetry {
    val intent = context.registerReceiver(null, batteryIntentFilter)
    val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
    val pct = if (level >= 0 && scale > 0) (level * 100) / scale else 0
    val tempC = (intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10f
    val voltageMv = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
    val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
      ?: BatteryManager.BATTERY_STATUS_UNKNOWN
    val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
    val statusLabel = when (status) {
      BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
      BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging"
      BatteryManager.BATTERY_STATUS_FULL -> "Full"
      BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Not charging"
      else -> "Unknown"
    }

    val rawUa = batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
    val currentMa = rawUa / 1000
    val normalized = (abs(currentMa).toFloat() / 3000f).coerceIn(0f, 1f)
    val updatedHistory = (previousHistory + normalized).takeLast(30)

    return BatteryTelemetry(
      levelPercent = pct,
      temperatureC = tempC,
      voltageMv = voltageMv,
      currentMa = currentMa,
      isCharging = isCharging,
      statusLabel = statusLabel,
      currentHistory = updatedHistory,
    )
  }

  suspend fun sampleSystem(previousHistory: List<Float>): SystemTelemetry {
    val batch = RootShell.readBatch(
      listOf(
        "/proc/version",
        "/proc/loadavg",
        "/proc/sys/kernel/random/entropy_avail",
        "/sys/module/wireguard/version",
      ),
    )
    val elapsed = SystemClock.elapsedRealtime()
    val awake = SystemClock.uptimeMillis()
    val deepSleep = (elapsed - awake).coerceAtLeast(0L)
    val kernel = batch["/proc/version"]?.lineSequence()?.firstOrNull().orEmpty()
    val loadParts = batch["/proc/loadavg"]?.split(Regex("\\s+"))?.take(3).orEmpty()
    val load1m = loadParts.getOrNull(0) ?: "—"
    val load5m = loadParts.getOrNull(1) ?: "—"
    val load15m = loadParts.getOrNull(2) ?: "—"
    val loadNorm = ((load1m.toFloatOrNull() ?: 0f) / 40f).coerceIn(0f, 1f)
    val entropy = batch["/proc/sys/kernel/random/entropy_avail"]?.toIntOrNull() ?: 0
    val wg = batch["/sys/module/wireguard/version"]

    return SystemTelemetry(
      kernelVersion = kernel.ifEmpty { System.getProperty("os.version").orEmpty() },
      loadAverage = loadParts.joinToString(" ").ifEmpty { "—" },
      load1m = load1m,
      load5m = load5m,
      load15m = load15m,
      loadHistory = (previousHistory + loadNorm).takeLast(30),
      uptimeMs = elapsed,
      deepSleepMs = deepSleep,
      entropyAvail = entropy,
      wireGuardVersion = wg,
    )
  }

  private var prevIoReadSectors = 0L
  private var prevIoWriteSectors = 0L
  private var prevIoTimestampMs = 0L

  suspend fun sampleThermalZones(): List<ThermalZoneSnapshot> {
    val lines = RootShell.readThermalZones()
    return lines.mapNotNull { line ->
      val idx = line.indexOf('|')
      if (idx <= 0) return@mapNotNull null
      val name = line.substring(0, idx).trim()
      val raw = line.substring(idx + 1).trim().toFloatOrNull() ?: return@mapNotNull null
      val tempC = if (raw > 1000f) raw / 1000f else if (raw > 200f) raw / 10f else raw
      if (tempC in -20f..150f) ThermalZoneSnapshot(name, tempC) else null
    }
  }

  suspend fun sampleIo(): IoTelemetry {
    val raw = RootShell.readFile("/proc/diskstats") ?: return IoTelemetry()
    val nowMs = SystemClock.elapsedRealtime()
    var readSec = 0L
    var writeSec = 0L
    val physDev = Regex("^(sd[a-z]|mmcblk\\d+|nvme\\d+n\\d+)$")
    raw.lineSequence().forEach { line ->
      val cols = line.trim().split(Regex("\\s+"))
      val dev = cols.getOrNull(2).orEmpty()
      if (physDev.matches(dev)) {
        readSec += cols.getOrNull(5)?.toLongOrNull() ?: 0L
        writeSec += cols.getOrNull(9)?.toLongOrNull() ?: 0L
      }
    }
    val elapsedMs = (nowMs - prevIoTimestampMs).coerceAtLeast(100L)
    val dRead = if (prevIoTimestampMs > 0L) {
      (((readSec - prevIoReadSectors).coerceAtLeast(0L) * 512L) * 1000L) / (1024L * elapsedMs)
    } else 0L
    val dWrite = if (prevIoTimestampMs > 0L) {
      (((writeSec - prevIoWriteSectors).coerceAtLeast(0L) * 512L) * 1000L) / (1024L * elapsedMs)
    } else 0L
    prevIoReadSectors = readSec
    prevIoWriteSectors = writeSec
    prevIoTimestampMs = nowMs
    return IoTelemetry(readKbPerSec = dRead, writeKbPerSec = dWrite)
  }

  suspend fun sampleTopProcesses(): List<TopProcessSnapshot> {
    val res = RootShell.exec("ps -A -o PID,PCPU,NAME 2>/dev/null | tail -n +2")
    return res.out.mapNotNull { line ->
      val cols = line.trim().split(Regex("\\s+"), limit = 3)
      if (cols.size < 3) return@mapNotNull null
      val cpu = cols[1].toFloatOrNull() ?: return@mapNotNull null
      Triple(cols[0], cpu, cols[2])
    }
      .sortedByDescending { it.second }
      .take(10)
      .map { TopProcessSnapshot(it.first, "${"%.1f".format(it.second)}%", it.third) }
  }
}
