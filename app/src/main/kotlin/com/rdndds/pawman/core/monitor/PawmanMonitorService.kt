package com.rdndds.pawman.core.monitor

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.IconCompat
import com.rdndds.pawman.MainActivity
import com.rdndds.pawman.core.datastore.PawmanPreferences
import com.rdndds.pawman.feature.monitor.MonitorRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs

class PawmanMonitorService : Service() {
  private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private lateinit var repository: MonitorRepository
  private lateinit var powerManager: PowerManager
  private lateinit var notificationManager: NotificationManagerCompat
  private var pollingJob: Job? = null

  private var sessionStartElapsed = 0L
  private var sessionStartUptime = 0L
  private var screenOnAccumMs = 0L
  private var screenOffAccumMs = 0L
  private var lastScreenToggleElapsed = 0L
  private var screenCurrentlyOn = true

  private val systemReceiver = object : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
      val now = SystemClock.elapsedRealtime()
      when (intent?.action) {
        Intent.ACTION_SCREEN_ON -> {
          if (!screenCurrentlyOn) {
            screenOffAccumMs += (now - lastScreenToggleElapsed).coerceAtLeast(0L)
            lastScreenToggleElapsed = now
            screenCurrentlyOn = true
          }
          startPolling()
        }
        Intent.ACTION_SCREEN_OFF -> {
          if (screenCurrentlyOn) {
            screenOnAccumMs += (now - lastScreenToggleElapsed).coerceAtLeast(0L)
            lastScreenToggleElapsed = now
            screenCurrentlyOn = false
          }
          stopPolling()
        }
        Intent.ACTION_POWER_CONNECTED, Intent.ACTION_POWER_DISCONNECTED -> {
          serviceScope.launch { sampleAndPost() }
        }
      }
    }
  }

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onCreate() {
    super.onCreate()
    repository = MonitorRepository(applicationContext)
    powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
    notificationManager = NotificationManagerCompat.from(this)

    sessionStartElapsed = SystemClock.elapsedRealtime()
    sessionStartUptime = SystemClock.uptimeMillis()
    lastScreenToggleElapsed = sessionStartElapsed
    screenCurrentlyOn = powerManager.isInteractive

    ensureChannel()
    val initial = buildNotification(
      title = "Pawman Monitor",
      subtitle = "Starting live telemetry...",
      expanded = "Collecting CPU, GPU, memory, and battery telemetry.",
      badgeText = "PM",
    )
    ServiceCompat.startForeground(
      this,
      NOTIF_ID,
      initial,
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
      } else {
        0
      },
    )

    val filter = IntentFilter().apply {
      addAction(Intent.ACTION_SCREEN_ON)
      addAction(Intent.ACTION_SCREEN_OFF)
      addAction(Intent.ACTION_POWER_CONNECTED)
      addAction(Intent.ACTION_POWER_DISCONNECTED)
    }
    ContextCompat.registerReceiver(this, systemReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)

    if (screenCurrentlyOn) {
      startPolling()
    } else {
      serviceScope.launch { sampleAndPost() }
    }
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (intent?.action == ACTION_STOP) {
      serviceScope.launch {
        PawmanPreferences(applicationContext).setMonitorNotificationEnabled(false)
      }
      stopForeground(STOP_FOREGROUND_REMOVE)
      stopSelf()
      return START_NOT_STICKY
    }
    return START_STICKY
  }

  override fun onDestroy() {
    stopPolling()
    runCatching { unregisterReceiver(systemReceiver) }
    serviceScope.cancel()
    super.onDestroy()
  }

  private fun startPolling() {
    if (pollingJob?.isActive == true) return
    pollingJob = serviceScope.launch {
      while (isActive) {
        if (powerManager.isInteractive) {
          runCatching { sampleAndPost() }
        }
        delay(POLL_INTERVAL_MS)
      }
    }
  }

  private fun stopPolling() {
    pollingJob?.cancel()
    pollingJob = null
  }

  private suspend fun sampleAndPost() {
    val cpu = repository.sampleCpu(emptyList())
    val gpu = repository.sampleGpu(emptyList())
    val mem = repository.sampleMemory(emptyList())
    val bat = repository.sampleBattery(emptyList())

    val currentMa = bat.currentMa
    val absMa = abs(currentMa)
    val watts = abs(bat.voltageMv * currentMa) / 1_000_000f
    val charging = bat.isCharging || bat.statusLabel.equals("Full", ignoreCase = true)

    val title = buildString {
      append("${bat.levelPercent}% · ${String.format(Locale.US, "%.1f", bat.temperatureC)}°C · ")
      if (bat.statusLabel.equals("Full", ignoreCase = true)) {
        append("Full")
      } else if (charging) {
        append("⚡ +${absMa} mA")
        if (watts >= 0.5f) {
          append(" (${String.format(Locale.US, "%.1f", watts)}W)")
        }
      } else {
        append("-${absMa} mA")
      }
    }

    val peakMhz = cpu.cores.maxOfOrNull { it.curFreqMhz } ?: 0
    val usedGb = mem.ramUsedMb / 1024f
    val totalGb = mem.ramTotalMb / 1024f
    val subtitle = buildString {
      append("CPU ${cpu.totalLoadPercent}%")
      if (peakMhz > 0) append(" (${peakMhz} MHz)")
      if (gpu.curFreqMhz > 0) append(" · GPU ${gpu.curFreqMhz} MHz")
      if (mem.ramTotalMb > 0L) {
        append(" · RAM ${String.format(Locale.US, "%.1f", usedGb)}/${String.format(Locale.US, "%.0f", totalGb)}G")
      }
    }

    val now = SystemClock.elapsedRealtime()
    val screenOnMs = screenOnAccumMs + if (screenCurrentlyOn) (now - lastScreenToggleElapsed) else 0L
    val screenOffMs = screenOffAccumMs + if (!screenCurrentlyOn) (now - lastScreenToggleElapsed) else 0L
    val elapsedDelta = (now - sessionStartElapsed).coerceAtLeast(0L)
    val uptimeDelta = (SystemClock.uptimeMillis() - sessionStartUptime).coerceAtLeast(0L)
    val deepSleepMs = (elapsedDelta - uptimeDelta).coerceAtLeast(0L)

    val expanded = buildString {
      if (charging && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val bm = getSystemService(BatteryManager::class.java)
        val remaining = bm?.computeChargeTimeRemaining() ?: -1L
        if (remaining > 0L) {
          appendLine("Until full: ${formatDuration(remaining)}")
        }
      }
      appendLine(subtitle)
      appendLine("Screen On: ${formatDuration(screenOnMs)} · Off: ${formatDuration(screenOffMs)}")
      append("Deep Sleep: ${formatDuration(deepSleepMs)} · Voltage: ${bat.voltageMv} mV")
    }

    val notification = buildNotification(
      title = title,
      subtitle = subtitle,
      expanded = expanded,
      badgeText = "${bat.levelPercent}",
    )

    if (notificationManager.areNotificationsEnabled()) {
      try {
        notificationManager.notify(NOTIF_ID, notification)
      } catch (_: SecurityException) {
      }
    }
  }

  private fun buildNotification(
    title: String,
    subtitle: String,
    expanded: String,
    badgeText: String,
  ): Notification {
    val openIntent = PendingIntent.getActivity(
      this,
      0,
      Intent(this, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
      },
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    val stopIntent = PendingIntent.getService(
      this,
      1,
      Intent(this, PawmanMonitorService::class.java).apply { action = ACTION_STOP },
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    return NotificationCompat.Builder(this, CHANNEL_ID)
      .setSmallIcon(createBadgeIcon(badgeText))
      .setContentTitle(title)
      .setContentText(subtitle)
      .setStyle(NotificationCompat.BigTextStyle().bigText(expanded))
      .setOngoing(true)
      .setOnlyAlertOnce(true)
      .setSilent(true)
      .setPriority(NotificationCompat.PRIORITY_LOW)
      .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
      .setContentIntent(openIntent)
      .addAction(0, "Stop", stopIntent)
      .build()
  }

  private fun createBadgeIcon(text: String): IconCompat {
    val size = 64
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.WHITE
      textAlign = Paint.Align.CENTER
      typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
      textSize = if (text.length >= 3) 34f else 44f
    }
    val y = (size / 2f) - ((paint.descent() + paint.ascent()) / 2f)
    canvas.drawText(text, size / 2f, y, paint)
    return IconCompat.createWithBitmap(bitmap)
  }

  private fun ensureChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val manager = getSystemService(NotificationManager::class.java) ?: return
      val channel = NotificationChannel(
        CHANNEL_ID,
        "Live Telemetry Monitor",
        NotificationManager.IMPORTANCE_LOW,
      ).apply {
        description = "Persistent CPU, GPU, RAM, and battery telemetry notification"
        setShowBadge(false)
        enableLights(false)
        enableVibration(false)
      }
      manager.createNotificationChannel(channel)
    }
  }

  private fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    return if (h > 0L) "${h}h ${m}m" else "${m}m"
  }

  companion object {
    private const val CHANNEL_ID = "pawman_live_monitor"
    private const val NOTIF_ID = 1728
    private const val POLL_INTERVAL_MS = 3_000L
    const val ACTION_STOP = "com.rdndds.pawman.action.STOP_MONITOR_NOTIF"

    fun start(context: Context) {
      val intent = Intent(context, PawmanMonitorService::class.java)
      ContextCompat.startForegroundService(context, intent)
    }

    fun stop(context: Context) {
      context.stopService(Intent(context, PawmanMonitorService::class.java))
    }
  }
}
