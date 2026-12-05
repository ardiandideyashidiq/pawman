package com.rdndds.pawman.feature.batterytips

import android.app.Application
import android.content.ContentResolver
import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SyncDisabled
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.rdndds.pawman.core.datastore.PawmanPreferences
import com.rdndds.pawman.core.root.RootShell
import com.rdndds.pawman.core.sysfs.GpuControl
import com.rdndds.pawman.core.sysfs.GpuType
import com.rdndds.pawman.core.sysfs.HardwareDetectors
import com.rdndds.pawman.ui.components.PawmanToaster
import com.rdndds.pawman.ui.theme.PawmanMotion
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class CpuUnderclockTier(val label: String, val factor: Double) {
  OFF("Off", 1.0),
  P25("-25%", 0.75),
  P50("-50%", 0.50),
  P75("-75%", 0.25),
}

suspend fun applyCpuUnderclock(tier: CpuUnderclockTier): Boolean {
  val clusters = HardwareDetectors.detectCpuClusters()
  if (clusters.isEmpty()) return false
  val lockReadOnly = tier != CpuUnderclockTier.OFF
  var ok = true
  for (cluster in clusters) {
    val base = cluster.policyPath
    val batch = RootShell.readBatch(
      listOf("$base/scaling_available_frequencies", "$base/scaling_min_freq"),
    )
    val avail = batch["$base/scaling_available_frequencies"]
      ?.split(Regex("\\s+"))
      ?.mapNotNull { it.toLongOrNull() }
      ?.distinct()
      ?.sorted()
      .orEmpty()
    val rawTarget = (cluster.maxFreqKhz * tier.factor).toLong().coerceAtLeast(300_000L)
    val target = if (avail.isNotEmpty()) {
      avail.minByOrNull { kotlin.math.abs(it - rawTarget) } ?: rawTarget
    } else {
      rawTarget
    }
    val curMin = batch["$base/scaling_min_freq"]?.toLongOrNull() ?: 0L
    val minToWrite = if (curMin > target) avail.firstOrNull() ?: target else null

    val coreBase = cluster.policyPath
    if (minToWrite != null) {
      RootShell.writeSysfs("$coreBase/scaling_min_freq", minToWrite.toString(), lockReadOnly = false)
    }
    val res = RootShell.writeSysfs("$coreBase/scaling_max_freq", target.toString(), lockReadOnly = lockReadOnly)
    ok = ok && res
  }
  return ok
}

@Immutable
data class BatteryTipsUiState(
  val cpuTier: CpuUnderclockTier = CpuUnderclockTier.OFF,
  val gpuUnderclockEnabled: Boolean = false,
  val gpuSupported: Boolean = false,
  val powerSavingEnabled: Boolean = false,
  val autoSyncDisabled: Boolean = false,
  val statusMessage: String? = null,
)

class BatteryTipsViewModel(application: Application) : AndroidViewModel(application) {
  private val prefs = PawmanPreferences(application)
  private val _uiState = MutableStateFlow(
    BatteryTipsUiState(
      autoSyncDisabled = !ContentResolver.getMasterSyncAutomatically(),
    ),
  )
  val uiState: StateFlow<BatteryTipsUiState> = _uiState.asStateFlow()

  fun refresh() {
    viewModelScope.launch {
      val gpu = HardwareDetectors.detectGpu()
      val savedGpuOn = prefs.getBoolean("tip_gpu_underclock")
      val liveGpuOn = if (gpu.governorPath != null) {
        val curGov = RootShell.readFile(gpu.governorPath)?.trim()
        if (!curGov.isNullOrEmpty()) curGov == "powersave" else savedGpuOn
      } else {
        savedGpuOn
      }
      val lowPowerRes = RootShell.exec("settings get global low_power")
      val livePowerSaving = lowPowerRes.out.firstOrNull()?.trim()?.let {
        when (it) {
          "1" -> true
          "0" -> false
          else -> null
        }
      } ?: prefs.getBoolean("tip_power_saving")
      val savedTier = prefs.getString("tip_cpu_underclock")
        ?.let { name -> CpuUnderclockTier.entries.firstOrNull { it.name == name } }
        ?: CpuUnderclockTier.OFF
      _uiState.update {
        it.copy(
          cpuTier = savedTier,
          gpuSupported = gpu.type != GpuType.UNSUPPORTED,
          gpuUnderclockEnabled = liveGpuOn,
          powerSavingEnabled = livePowerSaving,
          autoSyncDisabled = !ContentResolver.getMasterSyncAutomatically(),
        )
      }
    }
  }

  fun setCpuUnderclock(tier: CpuUnderclockTier) {
    viewModelScope.launch {
      val ok = applyCpuUnderclock(tier)
      if (ok) prefs.setString("tip_cpu_underclock", tier.name)
      _uiState.update {
        it.copy(
          cpuTier = if (ok) tier else it.cpuTier,
          statusMessage = if (ok) "CPU underclock set (${tier.label})" else "Failed to apply CPU underclock",
        )
      }
    }
  }

  fun toggleGpuUnderclock(enabled: Boolean) {
    viewModelScope.launch {
      val gpu = HardwareDetectors.detectGpu()
      val govPath = gpu.governorPath
      val ok = if (govPath != null) {
        if (enabled) {
          val currentGov = RootShell.readFile(govPath).orEmpty()
          if (currentGov.isNotEmpty() && currentGov != "powersave" && currentGov != "dummy") {
            prefs.setString("tip_gpu_prev_gov", currentGov)
          }
          RootShell.writeSysfs(govPath, "powersave")
        } else {
          val savedPrev = prefs.getString("tip_gpu_prev_gov")
            ?.takeIf { it.isNotBlank() && it != "powersave" && it != "dummy" }
          val availGovsPath = when (gpu.type) {
            GpuType.ADRENO_KGSL -> "${gpu.basePath}/devfreq/available_governors"
            else -> "${gpu.basePath}/available_governors"
          }
          val availGovs = GpuControl.filterSelectableGovernors(
            available = RootShell.readFile(availGovsPath)
              ?.split(Regex("\\s+"))
              ?.filter { it.isNotBlank() && it != "powersave" }
              .orEmpty(),
            currentGov = "",
          )
          val preferred = if (gpu.type == GpuType.MALI_MTK_GED) {
            "userspace".takeIf { it in availGovs }
          } else {
            listOf("msm-adreno-tz", "simple_ondemand", "userspace")
              .firstOrNull { it in availGovs }
          }
          val candidates = listOfNotNull(
            savedPrev,
            preferred,
            availGovs.firstOrNull(),
          ).distinct()
          candidates.any { gov -> GpuControl.applyGovernor(gpu, gov) }
        }
      } else {
        false
      }
      if (ok || !enabled) prefs.setBoolean("tip_gpu_underclock", if (ok) enabled else false)
      _uiState.update {
        it.copy(
          gpuUnderclockEnabled = if (ok) enabled else if (!enabled) false else it.gpuUnderclockEnabled,
          statusMessage = if (ok) "GPU underclock ${if (enabled) "enabled" else "disabled"}" else if (!enabled) "GPU underclock disabled" else "Root required for GPU underclock",
        )
      }
    }
  }

  fun togglePowerSaving(enabled: Boolean) {
    viewModelScope.launch {
      val v = if (enabled) "1" else "0"
      val res = RootShell.exec(
        "settings put global low_power $v",
        "setprop fku.perf.profile ${if (enabled) "0" else "1"}",
      )
      if (res.isSuccess) prefs.setBoolean("tip_power_saving", enabled)
      _uiState.update {
        it.copy(
          powerSavingEnabled = if (res.isSuccess) enabled else it.powerSavingEnabled,
          statusMessage = if (res.isSuccess) "Power-saving profile ${if (enabled) "ON" else "OFF"}" else "Root required for power-saving profile",
        )
      }
    }
  }

  fun toggleDisableAutoSync(disable: Boolean) {
    ContentResolver.setMasterSyncAutomatically(!disable)
    _uiState.update {
      it.copy(
        autoSyncDisabled = disable,
        statusMessage = if (disable) "Auto-sync disabled" else "Auto-sync enabled",
      )
    }
  }

  fun clearStatusMessage() {
    _uiState.update { it.copy(statusMessage = null) }
  }
}

@Composable
fun BatteryTipsScreen(
  headerTrailing: @Composable () -> Unit,
  viewModel: BatteryTipsViewModel = viewModel(),
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val context = LocalContext.current

  LifecycleStartEffect(Unit) {
    viewModel.refresh()
    onStopOrDispose {}
  }

  LaunchedEffect(uiState.statusMessage) {
    uiState.statusMessage?.let { msg ->
      PawmanToaster.show(msg, isError = msg.contains("fail", ignoreCase = true) || msg.contains("required", ignoreCase = true))
      viewModel.clearStatusMessage()
    }
  }

  LazyColumn(
    modifier = Modifier
      .fillMaxSize()
      .statusBarsPadding(),
    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 112.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    item(key = "header") {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = "Battery Life Tips",
          style = MaterialTheme.typography.headlineLarge,
          fontWeight = FontWeight.Bold,
        )
        headerTrailing()
      }
    }

    item(key = "tip-cpu") {
      Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.padding(20.dp),
          verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(36.dp),
              ) {
                Box(contentAlignment = Alignment.Center) {
                  Icon(Icons.Rounded.Speed, contentDescription = null, modifier = Modifier.size(18.dp))
                }
              }
              Column {
                Text(
                  text = "CPU Underclock",
                  style = MaterialTheme.typography.titleMedium,
                  fontWeight = FontWeight.Bold,
                )
                Text(
                  text = "Cap per-cluster scaling_max_freq",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }

          Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
              horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              CpuUnderclockTier.entries.forEach { tier ->
                val selected = tier == uiState.cpuTier
                val bg by animateColorAsState(
                  targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                  animationSpec = PawmanMotion.defaultEffects(),
                  label = "tier-bg",
                )
                val fg by animateColorAsState(
                  targetValue = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                  else MaterialTheme.colorScheme.onSurfaceVariant,
                  animationSpec = PawmanMotion.defaultEffects(),
                  label = "tier-fg",
                )
                Surface(
                  onClick = { viewModel.setCpuUnderclock(tier) },
                  shape = CircleShape,
                  color = bg,
                  contentColor = fg,
                  modifier = Modifier.weight(1f),
                ) {
                  Box(
                    modifier = Modifier
                      .fillMaxWidth()
                      .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                  ) {
                    Text(
                      text = tier.label,
                      style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                      fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    )
                  }
                }
              }
            }
          }
        }
      }
    }

    item(key = "quick-toggles") {
      Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.padding(20.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Text(
            text = "Quick Optimizations",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
          )
          if (uiState.gpuSupported) {
            TipToggleRow(
              icon = Icons.Rounded.Memory,
              title = "Underclock GPU",
              subtitle = "Switch GPU governor to powersave",
              checked = uiState.gpuUnderclockEnabled,
              onCheckedChange = viewModel::toggleGpuUnderclock,
            )
          }
          TipToggleRow(
            icon = Icons.Rounded.BatterySaver,
            title = "Power-Saving Profile",
            subtitle = "Android low_power + fku.perf.profile",
            checked = uiState.powerSavingEnabled,
            onCheckedChange = viewModel::togglePowerSaving,
          )
          TipToggleRow(
            icon = Icons.Rounded.SyncDisabled,
            title = "Disable Auto-Sync",
            subtitle = "Stops background account sync wakelocks",
            checked = uiState.autoSyncDisabled,
            onCheckedChange = viewModel::toggleDisableAutoSync,
          )
        }
      }
    }

    item(key = "system-shortcuts") {
      Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.padding(20.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Text(
            text = "System Shortcuts",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
          )
          ShortcutRow(
            icon = Icons.Rounded.Sync,
            title = "Account Sync Settings",
            subtitle = "Manage per-account background sync",
            onClick = { context.startActivity(Intent(Settings.ACTION_SYNC_SETTINGS)) },
          )
          ShortcutRow(
            icon = Icons.Rounded.BatteryStd,
            title = "App Standby & Doze",
            subtitle = "Review apps exempted from Doze mode",
            onClick = { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) },
          )
        }
      }
    }
  }
}

@Composable
private fun TipToggleRow(
  icon: ImageVector,
  title: String,
  subtitle: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
) {
  val bg by animateColorAsState(
    targetValue = if (checked) MaterialTheme.colorScheme.surfaceContainerHigh
    else MaterialTheme.colorScheme.surfaceContainerLow,
    animationSpec = PawmanMotion.defaultEffects(),
    label = "tip-row-bg",
  )
  Surface(
    shape = MaterialTheme.shapes.medium,
    color = bg,
    modifier = Modifier.fillMaxWidth(),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 12.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Surface(
        shape = CircleShape,
        color = if (checked) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = if (checked) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(36.dp),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        }
      }
      Column(modifier = Modifier.weight(1f)) {
        Text(text = title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
  }
}

@Composable
private fun ShortcutRow(
  icon: ImageVector,
  title: String,
  subtitle: String,
  onClick: () -> Unit,
) {
  Surface(
    onClick = onClick,
    shape = MaterialTheme.shapes.medium,
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
    modifier = Modifier.fillMaxWidth(),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 12.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        modifier = Modifier.size(36.dp),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        }
      }
      Column(modifier = Modifier.weight(1f)) {
        Text(text = title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
      Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
  }
}
