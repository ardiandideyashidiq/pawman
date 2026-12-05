package com.rdndds.pawman.feature.monitor

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.rdndds.pawman.RootStatus
import com.rdndds.pawman.core.sysfs.GpuType
import com.rdndds.pawman.ui.components.BentoMetricCard
import com.rdndds.pawman.ui.components.ExpressiveSparkline
import com.rdndds.pawman.ui.components.SpringProgressBar
import com.rdndds.pawman.ui.theme.PawmanMotion

@Composable
fun LiveMonitorScreen(
  rootStatus: RootStatus,
  headerTrailing: @Composable () -> Unit,
  viewModel: MonitorViewModel = viewModel(),
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()

  LifecycleStartEffect(Unit) {
    viewModel.startPolling()
    onStopOrDispose { viewModel.stopPolling() }
  }

  var cpuExpanded by rememberSaveable { mutableStateOf(true) }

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
          text = "Live Monitor",
          style = MaterialTheme.typography.headlineLarge,
          fontWeight = FontWeight.Bold,
        )
        headerTrailing()
      }
    }

    item(key = "section-selector") {
      Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(4.dp),
          horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          MonitorSection.entries.forEach { sec ->
            val selected = sec == uiState.selectedSection
            val bg by animateColorAsState(
              targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
              animationSpec = PawmanMotion.defaultEffects(),
              label = "monitor-seg-bg",
            )
            val fg by animateColorAsState(
              targetValue = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
              else MaterialTheme.colorScheme.onSurfaceVariant,
              animationSpec = PawmanMotion.defaultEffects(),
              label = "monitor-seg-fg",
            )
            Surface(
              onClick = { viewModel.selectSection(sec) },
              shape = CircleShape,
              color = bg,
              contentColor = fg,
              modifier = Modifier.weight(1f),
            ) {
              Box(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(vertical = 11.dp),
                contentAlignment = Alignment.Center,
              ) {
                Text(
                  text = sec.label,
                  style = MaterialTheme.typography.labelLarge,
                  fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                )
              }
            }
          }
        }
      }
    }

    item(key = "section-body") {
      AnimatedContent(
        targetState = uiState.selectedSection,
        transitionSpec = {
          val dir = if (targetState.ordinal > initialState.ordinal) 1 else -1
          (slideInHorizontally(PawmanMotion.fastSpatial()) { it / 6 * dir } +
            fadeIn(PawmanMotion.defaultEffects())) togetherWith
            (slideOutHorizontally(PawmanMotion.fastSpatial()) { -it / 6 * dir } +
              fadeOut(PawmanMotion.fastEffects()))
        },
        label = "monitor-section-switch",
      ) { section ->
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
          when (section) {
            MonitorSection.COMPUTE -> {
              val chevronRotation by animateFloatAsState(
                targetValue = if (cpuExpanded) 180f else 0f,
                animationSpec = PawmanMotion.fastSpatial(),
                label = "cpu-chevron",
              )
              BentoMetricCard(
                title = "CPU LOAD",
                valueText = "${uiState.cpu.totalLoadPercent}%",
                subtitle = "",
                expanded = cpuExpanded,
                onClick = { cpuExpanded = !cpuExpanded },
                headerTrailing = {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                  ) {
                    Surface(
                      shape = CircleShape,
                      color = MaterialTheme.colorScheme.secondaryContainer,
                      contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ) {
                      Text(
                        text = "${uiState.cpu.cores.count { it.online }}/${uiState.cpu.cores.size} Online",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                      )
                    }
                    Icon(
                      Icons.Rounded.ExpandMore,
                      contentDescription = "Toggle cores",
                      modifier = Modifier.rotate(chevronRotation),
                      tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                },
              ) {
                ExpressiveSparkline(
                  samples = uiState.cpu.loadHistory,
                  lineColor = MaterialTheme.colorScheme.primary,
                )
                AnimatedVisibility(
                  visible = cpuExpanded,
                  enter = expandVertically(PawmanMotion.fastSpatial()) + fadeIn(PawmanMotion.defaultEffects()),
                  exit = shrinkVertically(PawmanMotion.fastSpatial()) + fadeOut(PawmanMotion.fastEffects()),
                ) {
                  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    uiState.cpu.cores.chunked(2).forEach { pair ->
                      Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                      ) {
                        pair.forEach { core ->
                          Surface(
                            modifier = Modifier.weight(1f),
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                          ) {
                            Column(
                              modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                              verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                              Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                              ) {
                                Text(
                                  text = "CPU ${core.coreIndex}",
                                  style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                  fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                  text = if (core.online) "${core.curFreqMhz} MHz" else "Off",
                                  style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                              }
                              SpringProgressBar(progress = core.utilization)
                            }
                          }
                        }
                        if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                      }
                    }
                  }
                }
              }

              if (uiState.gpu.type != GpuType.UNSUPPORTED) {
                BentoMetricCard(
                  title = "GPU • ${uiState.gpu.type.name.replace('_', ' ')}",
                  valueText = "${uiState.gpu.curFreqMhz} MHz",
                  subtitle = "Max ${uiState.gpu.maxFreqMhz} MHz • ${uiState.gpu.governor}",
                  accentColor = MaterialTheme.colorScheme.tertiary,
                  headerTrailing = {
                    Surface(
                      shape = CircleShape,
                      color = MaterialTheme.colorScheme.tertiaryContainer,
                      contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    ) {
                      Text(
                        text = "${uiState.gpu.busyPercent}%",
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                      )
                    }
                  },
                ) {
                  ExpressiveSparkline(
                    samples = uiState.gpu.loadHistory,
                    lineColor = MaterialTheme.colorScheme.tertiary,
                  )
                  SpringProgressBar(
                    progress = uiState.gpu.busyPercent / 100f,
                    barColor = MaterialTheme.colorScheme.tertiary,
                  )
                }
              }

              val mem = uiState.memory
              BentoMetricCard(
                title = "MEMORY",
                valueText = "${mem.ramUsedMb} / ${mem.ramTotalMb} MB",
                subtitle = "",
                accentColor = MaterialTheme.colorScheme.secondary,
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  StatTile("Available", "${mem.ramAvailableMb} MB", Modifier.weight(1f))
                  StatTile("RAM Used", "${(mem.ramRatio * 100).toInt()}%", Modifier.weight(1f))
                  if (mem.zramActive) {
                    StatTile("ZRAM", "${mem.zramUsedMb} MB", Modifier.weight(1f))
                  }
                }
                ExpressiveSparkline(
                  samples = mem.ramHistory,
                  lineColor = MaterialTheme.colorScheme.secondary,
                )
                SpringProgressBar(
                  progress = mem.ramRatio,
                  barColor = MaterialTheme.colorScheme.secondary,
                )
              }
            }

            MonitorSection.POWER -> {
              val bat = uiState.battery
              BentoMetricCard(
                title = "BATTERY • ${bat.statusLabel.uppercase()}",
                valueText = "${bat.levelPercent}%",
                subtitle = "",
                accentColor = if (bat.isCharging) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  StatTile("Current", "${bat.currentMa} mA", Modifier.weight(1f))
                  StatTile("Temp", "${"%.1f".format(bat.temperatureC)} °C", Modifier.weight(1f))
                  StatTile("Voltage", "${bat.voltageMv} mV", Modifier.weight(1f))
                }
                ExpressiveSparkline(
                  samples = bat.currentHistory,
                  lineColor = if (bat.isCharging) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
                )
              }

              BentoMetricCard(
                title = "THERMAL ZONES",
                valueText = "${uiState.thermalZones.size} sensors",
                subtitle = "",
              ) {
                if (uiState.thermalZones.isEmpty()) {
                  val emptyText = when {
                    rootStatus != RootStatus.GRANTED -> "Root access required to read thermal sensors"
                    uiState.cpu.loadHistory.isEmpty() -> "Reading thermal sensors..."
                    else -> "No thermal sensors available"
                  }
                  Text(
                    text = emptyText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                } else {
                  uiState.thermalZones.chunked(2).forEach { pair ->
                    Row(
                      modifier = Modifier.fillMaxWidth(),
                      horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                      pair.forEach { z ->
                        val tempColor = when {
                          z.tempC >= 65f -> MaterialTheme.colorScheme.error
                          z.tempC >= 45f -> MaterialTheme.colorScheme.tertiary
                          else -> MaterialTheme.colorScheme.primary
                        }
                        Surface(
                          modifier = Modifier.weight(1f),
                          shape = MaterialTheme.shapes.medium,
                          color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                          Row(
                            modifier = Modifier
                              .fillMaxWidth()
                              .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                          ) {
                            Row(
                              modifier = Modifier.weight(1f),
                              verticalAlignment = Alignment.CenterVertically,
                              horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                              Icon(
                                Icons.Rounded.Thermostat,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = tempColor,
                              )
                              Text(
                                text = z.name,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                              )
                            }
                            Text(
                              text = "${"%.1f".format(z.tempC)}°",
                              style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                              fontWeight = FontWeight.Bold,
                              color = tempColor,
                            )
                          }
                        }
                      }
                      if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                    }
                  }
                }
              }
            }

            MonitorSection.SYSTEM -> {
              val sys = uiState.system
              val awakeMs = (sys.uptimeMs - sys.deepSleepMs).coerceAtLeast(0L)
              val deepSleepRatio = if (sys.uptimeMs > 0L) (sys.deepSleepMs.toFloat() / sys.uptimeMs).coerceIn(0f, 1f) else 0f
              val deepSleepPct = (deepSleepRatio * 100).toInt()

              BentoMetricCard(
                title = "DEEP SLEEP & UPTIME",
                valueText = "$deepSleepPct% Deep Sleep",
                subtitle = "Total uptime ${formatDuration(sys.uptimeMs)}",
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  StatTile("Deep Sleep", formatDuration(sys.deepSleepMs), Modifier.weight(1f))
                  StatTile("Awake", formatDuration(awakeMs), Modifier.weight(1f))
                  StatTile("Entropy", "${sys.entropyAvail} b", Modifier.weight(1f))
                }
                SpringProgressBar(progress = deepSleepRatio, barColor = MaterialTheme.colorScheme.primary)
              }

              BentoMetricCard(
                title = "SYSTEM LOAD & STORAGE I/O",
                valueText = "R ${uiState.io.readKbPerSec} • W ${uiState.io.writeKbPerSec} KB/s",
                subtitle = sys.wireGuardVersion?.let { "WireGuard $it" } ?: "",
                accentColor = MaterialTheme.colorScheme.secondary,
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  StatTile("1m Load", sys.load1m, Modifier.weight(1f))
                  StatTile("5m Load", sys.load5m, Modifier.weight(1f))
                  StatTile("15m Load", sys.load15m, Modifier.weight(1f))
                }
                ExpressiveSparkline(
                  samples = sys.loadHistory,
                  lineColor = MaterialTheme.colorScheme.secondary,
                )
                if (sys.kernelVersion.isNotEmpty()) {
                  Text(
                    text = sys.kernelVersion,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 4,
                  )
                }
              }

              BentoMetricCard(
                title = "TOP PROCESSES",
                valueText = "${uiState.topProcesses.size} active",
                subtitle = "",
                accentColor = MaterialTheme.colorScheme.tertiary,
              ) {
                if (uiState.topProcesses.isEmpty()) {
                  val emptyText = when {
                    rootStatus != RootStatus.GRANTED -> "Root access required to inspect processes"
                    uiState.system.uptimeMs == 0L -> "Sampling active processes..."
                    else -> "No process data available"
                  }
                  Text(
                    text = emptyText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                } else {
                  uiState.topProcesses.forEach { p ->
                    Surface(
                      shape = MaterialTheme.shapes.medium,
                      color = MaterialTheme.colorScheme.surfaceContainerHigh,
                      modifier = Modifier.fillMaxWidth(),
                    ) {
                      Row(
                        modifier = Modifier
                          .fillMaxWidth()
                          .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                      ) {
                        Row(
                          modifier = Modifier.weight(1f),
                          verticalAlignment = Alignment.CenterVertically,
                          horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                          Icon(
                            Icons.Rounded.Terminal,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                          )
                          Text(
                            text = p.command,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                          )
                          Text(
                            text = "#${p.pid}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                          )
                        }
                        Surface(
                          shape = CircleShape,
                          color = MaterialTheme.colorScheme.primaryContainer,
                          contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ) {
                          Text(
                            text = p.cpuPercent,
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                          )
                        }
                      }
                    }
                  }
                }
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun StatTile(
  label: String,
  value: String,
  modifier: Modifier = Modifier,
) {
  Surface(
    modifier = modifier,
    shape = MaterialTheme.shapes.medium,
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Text(
        text = value,
        style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
        fontWeight = FontWeight.Bold,
      )
    }
  }
}

private fun formatDuration(ms: Long): String {
  val totalSec = (ms / 1000L).coerceAtLeast(0L)
  val hours = totalSec / 3600L
  val minutes = (totalSec % 3600L) / 60L
  return "${hours}h ${minutes}m"
}
