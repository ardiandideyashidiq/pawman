package com.rdndds.pawman.core.boot

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.rdndds.pawman.core.datastore.PawmanPreferences
import com.rdndds.pawman.core.root.RootShell
import com.rdndds.pawman.core.sysfs.GpuControl
import com.rdndds.pawman.core.sysfs.GpuType
import com.rdndds.pawman.core.sysfs.HardwareDetectors
import com.rdndds.pawman.feature.batterytips.CpuUnderclockTier
import com.rdndds.pawman.feature.batterytips.applyCpuUnderclock
import com.topjohnwu.superuser.Shell

class BootCompletedReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
    val work = OneTimeWorkRequestBuilder<BootRestoreWorker>().build()
    WorkManager.getInstance(context).enqueueUniqueWork(
      "pawman_boot_restore",
      ExistingWorkPolicy.KEEP,
      work,
    )
  }
}

class BootRestoreWorker(
  appContext: Context,
  params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
  override suspend fun doWork(): Result {
    if (!Shell.getShell().isRoot) {
      return if (runAttemptCount < 3) Result.retry() else Result.failure()
    }
    val prefs = PawmanPreferences(applicationContext)

    // Restore CPU clusters
    val clusters = HardwareDetectors.detectCpuClusters()
    for (cluster in clusters) {
      if (!prefs.getBoolean("cpu_boot_${cluster.id}")) continue
      val minKhz = prefs.getString("cpu_min_${cluster.id}")
      val maxKhz = prefs.getString("cpu_max_${cluster.id}")
      val gov = prefs.getString("cpu_gov_${cluster.id}")
      for (core in cluster.cores) {
        maxKhz?.let { maxStr ->
          val maxVal = maxStr.toLongOrNull() ?: 0L
          val lock = cluster.maxFreqKhz > 0L && maxVal > 0L && maxVal < cluster.maxFreqKhz
          RootShell.writeSysfs(
            "/sys/devices/system/cpu/cpu$core/cpufreq/scaling_max_freq",
            maxStr,
            lockReadOnly = lock,
          )
        }
        minKhz?.let { RootShell.writeSysfs("/sys/devices/system/cpu/cpu$core/cpufreq/scaling_min_freq", it) }
        gov?.let {
          RootShell.writeSysfs(
            "/sys/devices/system/cpu/cpu$core/cpufreq/scaling_governor",
            it,
            lockReadOnly = true,
          )
        }
      }
    }

    // Restore GPU settings
    if (prefs.getBoolean("gpu_boot")) {
      val gpu = HardwareDetectors.detectGpu()
      if (gpu.type != GpuType.UNSUPPORTED) {
        prefs.getString("gpu_max")?.toLongOrNull()?.let { max -> GpuControl.applyMaxFreq(gpu, max) }
        prefs.getString("gpu_gov")?.let { gov ->
          if (gov != "dummy" && gov != "MTK GED" && gov != "Hardware DVFS") {
            GpuControl.applyGovernor(gpu, gov)
          }
        }
      }
    }

    // Restore Battery Life Tips
    val savedTier = prefs.getString("tip_cpu_underclock")
      ?.let { name -> CpuUnderclockTier.entries.firstOrNull { it.name == name } }
    if (savedTier != null && savedTier != CpuUnderclockTier.OFF) {
      applyCpuUnderclock(savedTier)
    }
    if (prefs.getBoolean("tip_gpu_underclock")) {
      val gpu = HardwareDetectors.detectGpu()
      GpuControl.applyGovernor(gpu, "powersave")
    }
    if (prefs.getBoolean("tip_power_saving")) {
      RootShell.exec("settings put global low_power 1", "setprop fku.perf.profile 0")
    }

    return Result.success()
  }
}
