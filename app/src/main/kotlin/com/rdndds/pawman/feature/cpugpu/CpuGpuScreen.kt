package com.rdndds.pawman.feature.cpugpu

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.rdndds.pawman.core.sysfs.GpuType
import com.rdndds.pawman.ui.components.PawmanToaster
import com.rdndds.pawman.ui.components.SpringProgressBar
import com.rdndds.pawman.ui.theme.PawmanMotion

private sealed interface PickerSheet {
  data class CpuMin(val clusterIdx: Int) : PickerSheet
  data class CpuMax(val clusterIdx: Int) : PickerSheet
  data class CpuGov(val clusterIdx: Int) : PickerSheet
  data object GpuMax : PickerSheet
  data object GpuGov : PickerSheet
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CpuGpuScreen(
  headerTrailing: @Composable () -> Unit,
  viewModel: CpuGpuViewModel = viewModel(),
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  var activeSheet by remember { mutableStateOf<PickerSheet?>(null) }
  var confirmReset by remember { mutableStateOf(false) }

  LifecycleStartEffect(Unit) {
    viewModel.refresh()
    onStopOrDispose {}
  }

  LaunchedEffect(uiState.statusMessage) {
    uiState.statusMessage?.let { msg ->
      PawmanToaster.show(
        msg,
        isError = msg.contains("Failed", ignoreCase = true) || msg.contains("error", ignoreCase = true),
      )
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
          text = "CPU & GPU",
          style = MaterialTheme.typography.headlineLarge,
          fontWeight = FontWeight.Bold,
        )
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          if (uiState.clusters.isNotEmpty() || uiState.gpu.info.type != GpuType.UNSUPPORTED) {
            Surface(
              onClick = { confirmReset = true },
              shape = CircleShape,
              color = MaterialTheme.colorScheme.surfaceContainerHigh,
              contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
              ) {
                Icon(Icons.Rounded.RestartAlt, contentDescription = "Reset to defaults", modifier = Modifier.size(16.dp))
                Text(
                  text = "Reset",
                  style = MaterialTheme.typography.labelMedium,
                  fontWeight = FontWeight.SemiBold,
                )
              }
            }
          }
          headerTrailing()
        }
      }
    }

    if (uiState.clusters.isEmpty() && uiState.gpu.info.type == GpuType.UNSUPPORTED) {
      item(key = "empty-state") {
        Surface(
          shape = MaterialTheme.shapes.large,
          color = MaterialTheme.colorScheme.surfaceContainer,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Text(
              text = if (uiState.isLoading) "Loading CPU & GPU controls..." else "No CPU/GPU controls available",
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.SemiBold,
            )
            Text(
              text = if (uiState.isLoading) "Reading sysfs frequency tables" else "Root access is required to read and tune kernel frequencies.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    }

    if (uiState.clusters.isNotEmpty()) {
      item(key = "cluster-tabs") {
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
            uiState.clusters.forEachIndexed { idx, state ->
              val selected = idx == uiState.selectedClusterIndex
              val bg by animateColorAsState(
                targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer
                else Color.Transparent,
                animationSpec = PawmanMotion.defaultEffects(),
                label = "cluster-seg-bg",
              )
              val fg by animateColorAsState(
                targetValue = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                else MaterialTheme.colorScheme.onSurfaceVariant,
                animationSpec = PawmanMotion.defaultEffects(),
                label = "cluster-seg-fg",
              )
              Surface(
                onClick = { viewModel.selectCluster(idx) },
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
                    text = "${state.cluster.name} · ${state.cluster.cores.size}c",
                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                  )
                }
              }
            }
          }
        }
      }

      item(key = "cluster-hero") {
        AnimatedContent(
          targetState = uiState.selectedClusterIndex,
          transitionSpec = {
            val dir = if (targetState > initialState) 1 else -1
            (slideInHorizontally(PawmanMotion.fastSpatial()) { it / 6 * dir } +
              fadeIn(PawmanMotion.defaultEffects())) togetherWith
              (slideOutHorizontally(PawmanMotion.fastSpatial()) { -it / 6 * dir } +
                fadeOut(PawmanMotion.fastEffects()))
          },
          label = "cluster-switch",
        ) { idx ->
          val clusterState = uiState.clusters.getOrNull(idx) ?: return@AnimatedContent
          val coresLabel = if (clusterState.cluster.cores.size > 1) {
            "Cores ${clusterState.cluster.cores.first()}–${clusterState.cluster.cores.last()}"
          } else {
            "Core ${clusterState.cluster.cores.firstOrNull() ?: 0}"
          }
          val hwMin = clusterState.availableFreqsKhz.minOrNull() ?: 0L
          val hwMax = clusterState.availableFreqsKhz.maxOrNull() ?: clusterState.cluster.maxFreqKhz
          val span = (hwMax - hwMin).coerceAtLeast(1L)
          val minFrac = ((clusterState.minFreqKhz - hwMin).toFloat() / span).coerceIn(0f, 1f)
          val maxFrac = ((clusterState.maxFreqKhz - hwMin).toFloat() / span).coerceIn(minFrac, 1f)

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
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Text(
                    text = "${clusterState.cluster.name} Cluster",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                  )
                  Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                  ) {
                    Text(
                      text = coresLabel,
                      style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                      modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                  }
                }
                BootToggleChip(
                  enabled = clusterState.applyOnBoot,
                  onToggle = { viewModel.toggleClusterApplyOnBoot(idx, !clusterState.applyOnBoot) },
                )
              }

              // Side-by-side Min / Max interactive tiles
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                FreqEndpointTile(
                  label = "MIN",
                  value = "${clusterState.minFreqKhz / 1000L}",
                  unit = "MHz",
                  accent = MaterialTheme.colorScheme.secondary,
                  modifier = Modifier.weight(1f),
                  onClick = {
                    if (clusterState.availableFreqsKhz.isNotEmpty()) {
                      activeSheet = PickerSheet.CpuMin(idx)
                    }
                  },
                )
                FreqEndpointTile(
                  label = "MAX",
                  value = "${clusterState.maxFreqKhz / 1000L}",
                  unit = "MHz",
                  accent = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.weight(1f),
                  onClick = {
                    if (clusterState.availableFreqsKhz.isNotEmpty()) {
                      activeSheet = PickerSheet.CpuMax(idx)
                    }
                  },
                )
              }

              // Spring-animated frequency range bar
              FrequencyRangeBar(minFraction = minFrac, maxFraction = maxFrac)

              // Compact Governor row
              Surface(
                onClick = {
                  if (clusterState.availableGovernors.isNotEmpty()) {
                    activeSheet = PickerSheet.CpuGov(idx)
                  }
                },
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
              ) {
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                  Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.size(36.dp),
                  ) {
                    Box(contentAlignment = Alignment.Center) {
                      Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                  }
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text = "Governor",
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                      text = clusterState.governor.ifEmpty { "—" },
                      style = MaterialTheme.typography.titleMedium,
                      fontWeight = FontWeight.SemiBold,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                  }
                  Icon(
                    Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
            }
          }
        }
      }
    }

    if (uiState.cores.isNotEmpty()) {
      item(key = "core-control") {
        Surface(
          shape = MaterialTheme.shapes.large,
          color = MaterialTheme.colorScheme.surfaceContainer,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = "CPU Cores",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
              )
              Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
              ) {
                Text(
                  text = "${uiState.cores.count { it.online }} / ${uiState.cores.size} Online",
                  style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                  fontWeight = FontWeight.SemiBold,
                  modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
              }
            }

            uiState.cores.chunked(2).forEach { pair ->
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                pair.forEach { core ->
                  val clusterName = uiState.clusters
                    .firstOrNull { core.coreIndex in it.cluster.cores }
                    ?.cluster?.name.orEmpty()
                  val tileColor by animateColorAsState(
                    targetValue = if (core.online) MaterialTheme.colorScheme.surfaceContainerHigh
                    else MaterialTheme.colorScheme.surfaceContainerLow,
                    animationSpec = PawmanMotion.defaultEffects(),
                    label = "core-tile-bg",
                  )
                  Surface(
                    modifier = Modifier.weight(1f),
                    shape = MaterialTheme.shapes.medium,
                    color = tileColor,
                  ) {
                    Row(
                      modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                      horizontalArrangement = Arrangement.SpaceBetween,
                      verticalAlignment = Alignment.CenterVertically,
                    ) {
                      Column {
                        Text(
                          text = "CPU ${core.coreIndex}",
                          style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                          fontWeight = FontWeight.SemiBold,
                          color = if (core.online) MaterialTheme.colorScheme.onSurface
                          else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                          text = clusterName.ifEmpty { if (core.online) "Online" else "Offline" },
                          style = MaterialTheme.typography.labelSmall,
                          color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                      }
                      if (core.coreIndex == 0) {
                        Surface(
                          shape = CircleShape,
                          color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        ) {
                          Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                          ) {
                            Icon(
                              Icons.Rounded.Lock,
                              contentDescription = "Locked",
                              modifier = Modifier.size(12.dp),
                              tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                              text = "Locked",
                              style = MaterialTheme.typography.labelSmall,
                              color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                          }
                        }
                      } else {
                        Switch(
                          checked = core.online,
                          onCheckedChange = { viewModel.toggleCoreOnline(core.coreIndex, it) },
                        )
                      }
                    }
                  }
                }
                if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
              }
            }
          }
        }
      }
    }

    if (uiState.gpu.info.type != GpuType.UNSUPPORTED) {
      item(key = "gpu-unified") {
        val gpu = uiState.gpu
        val gpuMaxHw = gpu.availableFreqsRaw.maxOrNull() ?: gpu.maxFreqRaw
        val effectiveGpuMaxRaw = if (gpu.maxFreqRaw > 0L) gpu.maxFreqRaw else gpuMaxHw
        val gpuRatio = if (gpuMaxHw > 0L) (effectiveGpuMaxRaw.toFloat() / gpuMaxHw).coerceIn(0f, 1f) else 0f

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
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = "GPU",
                  style = MaterialTheme.typography.titleMedium,
                  fontWeight = FontWeight.Bold,
                )
                Surface(
                  shape = CircleShape,
                  color = MaterialTheme.colorScheme.tertiaryContainer,
                  contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                ) {
                  Text(
                    text = gpu.info.type.name.replace('_', ' '),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                  )
                }
              }
              BootToggleChip(
                enabled = gpu.applyOnBoot,
                onToggle = { viewModel.toggleGpuApplyOnBoot(!gpu.applyOnBoot) },
              )
            }

            Row(
              modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              FreqEndpointTile(
                label = "MAX CLOCK",
                value = formatGpuFreqNumber(effectiveGpuMaxRaw),
                unit = "MHz",
                accent = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier
                  .weight(1f)
                  .fillMaxHeight(),
                onClick = {
                  if (gpu.availableFreqsRaw.isNotEmpty()) {
                    activeSheet = PickerSheet.GpuMax
                  }
                },
              )
              Surface(
                onClick = {
                  if (gpu.availableGovernors.isNotEmpty()) {
                    activeSheet = PickerSheet.GpuGov
                  }
                },
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier
                  .weight(1f)
                  .fillMaxHeight(),
              ) {
                Column(
                  modifier = Modifier.padding(14.dp),
                  verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Text(
                      text = "GOVERNOR",
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.secondary,
                      fontWeight = FontWeight.SemiBold,
                    )
                    Icon(
                      Icons.Rounded.UnfoldMore,
                      contentDescription = null,
                      modifier = Modifier.size(16.dp),
                      tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                  Text(
                    text = gpu.governor.ifEmpty { "—" },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
              }
            }

            SpringProgressBar(progress = gpuRatio, barColor = MaterialTheme.colorScheme.tertiary)
          }
        }
      }
    }
  }

  activeSheet?.let { sheet ->
    ModalBottomSheet(onDismissRequest = { activeSheet = null }) {
      val title = when (sheet) {
        is PickerSheet.CpuMin -> "CPU Min Frequency"
        is PickerSheet.CpuMax -> "CPU Max Frequency"
        is PickerSheet.CpuGov -> "CPU Governor"
        is PickerSheet.GpuMax -> "GPU Max Frequency"
        is PickerSheet.GpuGov -> "GPU Governor"
      }
      Text(
        text = title,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
      )

      when (sheet) {
        is PickerSheet.CpuMin -> {
          val cluster = uiState.clusters.getOrNull(sheet.clusterIdx)
          val freqs = cluster?.availableFreqsKhz.orEmpty()
          val currentKhz = cluster?.minFreqKhz ?: 0L
          LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.navigationBarsPadding(),
          ) {
            gridItems(freqs) { khz ->
              val isSelected = khz == currentKhz || (currentKhz > 0L && khz / 1000L == currentKhz / 1000L)
              PickerOptionTile("${khz / 1000L} MHz", selected = isSelected) {
                viewModel.setClusterMinFreq(sheet.clusterIdx, khz)
                activeSheet = null
              }
            }
          }
        }
        is PickerSheet.CpuMax -> {
          val cluster = uiState.clusters.getOrNull(sheet.clusterIdx)
          val freqs = cluster?.availableFreqsKhz.orEmpty()
          val currentKhz = cluster?.maxFreqKhz ?: 0L
          LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.navigationBarsPadding(),
          ) {
            gridItems(freqs) { khz ->
              val isSelected = khz == currentKhz || (currentKhz > 0L && khz / 1000L == currentKhz / 1000L)
              PickerOptionTile("${khz / 1000L} MHz", selected = isSelected) {
                viewModel.setClusterMaxFreq(sheet.clusterIdx, khz)
                activeSheet = null
              }
            }
          }
        }
        PickerSheet.GpuMax -> {
          val gpu = uiState.gpu
          val effectiveCurrentRaw = if (gpu.maxFreqRaw > 0L) gpu.maxFreqRaw else (gpu.availableFreqsRaw.maxOrNull() ?: 0L)
          val effectiveCurrentMhz = normalizeGpuFreqMhz(effectiveCurrentRaw)
          LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.navigationBarsPadding(),
          ) {
            gridItems(gpu.availableFreqsRaw) { raw ->
              val isSelected = raw == effectiveCurrentRaw || (effectiveCurrentMhz > 0L && normalizeGpuFreqMhz(raw) == effectiveCurrentMhz)
              PickerOptionTile(formatGpuFreq(raw), selected = isSelected) {
                viewModel.setGpuMaxFreq(raw)
                activeSheet = null
              }
            }
          }
        }
        is PickerSheet.CpuGov -> {
          val cluster = uiState.clusters.getOrNull(sheet.clusterIdx)
          val govs = cluster?.availableGovernors.orEmpty()
          val currentGov = cluster?.governor.orEmpty()
          LazyColumn(
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.navigationBarsPadding(),
          ) {
            items(govs) { gov ->
              PickerOptionTile(gov, selected = gov == currentGov) {
                viewModel.setClusterGovernor(sheet.clusterIdx, gov)
                activeSheet = null
              }
            }
          }
        }
        PickerSheet.GpuGov -> {
          val gpu = uiState.gpu
          LazyColumn(
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.navigationBarsPadding(),
          ) {
            items(gpu.availableGovernors) { gov ->
              PickerOptionTile(gov, selected = gov == gpu.rawGovernor) {
                viewModel.setGpuGovernor(gov)
                activeSheet = null
              }
            }
          }
        }
      }
    }
  }

  if (confirmReset) {
    AlertDialog(
      onDismissRequest = { confirmReset = false },
      title = { Text("Reset CPU & GPU?") },
      text = { Text("Restore default min/max frequencies, stock governors, bring all CPU cores online, and clear Apply on Boot.") },
      confirmButton = {
        Button(
          onClick = {
            viewModel.resetToDefaults()
            confirmReset = false
          },
        ) {
          Text("Reset")
        }
      },
      dismissButton = {
        TextButton(onClick = { confirmReset = false }) {
          Text("Cancel")
        }
      },
    )
  }
}

@Composable
private fun BootToggleChip(
  enabled: Boolean,
  onToggle: () -> Unit,
) {
  val bg by animateColorAsState(
    targetValue = if (enabled) MaterialTheme.colorScheme.primaryContainer
    else MaterialTheme.colorScheme.surfaceContainerHigh,
    animationSpec = PawmanMotion.defaultEffects(),
    label = "boot-chip-bg",
  )
  val fg by animateColorAsState(
    targetValue = if (enabled) MaterialTheme.colorScheme.onPrimaryContainer
    else MaterialTheme.colorScheme.onSurfaceVariant,
    animationSpec = PawmanMotion.defaultEffects(),
    label = "boot-chip-fg",
  )
  Surface(
    onClick = onToggle,
    shape = CircleShape,
    color = bg,
    contentColor = fg,
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      Icon(Icons.Rounded.PowerSettingsNew, contentDescription = "Apply on boot", modifier = Modifier.size(14.dp))
      Text(
        text = "On boot",
        style = MaterialTheme.typography.labelMedium,
        fontWeight = if (enabled) FontWeight.Bold else FontWeight.Medium,
      )
    }
  }
}

@Composable
private fun FreqEndpointTile(
  label: String,
  value: String,
  unit: String,
  accent: Color,
  modifier: Modifier = Modifier,
  onClick: () -> Unit,
) {
  Surface(
    onClick = onClick,
    shape = MaterialTheme.shapes.medium,
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
    modifier = modifier,
  ) {
    Column(
      modifier = Modifier.padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = label,
          style = MaterialTheme.typography.labelSmall,
          color = accent,
          fontWeight = FontWeight.SemiBold,
        )
        Icon(
          Icons.Rounded.UnfoldMore,
          contentDescription = null,
          modifier = Modifier.size(16.dp),
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      Row(
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        Text(
          text = value,
          style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum"),
          fontWeight = FontWeight.Bold,
        )
        Text(
          text = unit,
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(bottom = 2.dp),
        )
      }
    }
  }
}

@Composable
private fun FrequencyRangeBar(
  minFraction: Float,
  maxFraction: Float,
  modifier: Modifier = Modifier,
) {
  val animMin by animateFloatAsState(
    targetValue = minFraction.coerceIn(0f, 1f),
    animationSpec = PawmanMotion.fastSpatial(),
    label = "range-min",
  )
  val animMax by animateFloatAsState(
    targetValue = maxFraction.coerceIn(animMin, 1f),
    animationSpec = PawmanMotion.fastSpatial(),
    label = "range-max",
  )
  val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
  val startColor = MaterialTheme.colorScheme.secondary
  val endColor = MaterialTheme.colorScheme.primary

  Canvas(
    modifier = modifier
      .fillMaxWidth()
      .height(10.dp),
  ) {
    val radius = CornerRadius(size.height / 2f, size.height / 2f)
    drawRoundRect(color = trackColor, size = size, cornerRadius = radius)
    val startX = size.width * animMin
    val endX = size.width * animMax
    val barWidth = (endX - startX).coerceAtLeast(size.height)
    drawRoundRect(
      brush = Brush.horizontalGradient(listOf(startColor, endColor), startX = startX, endX = startX + barWidth),
      topLeft = Offset(startX.coerceAtMost(size.width - barWidth), 0f),
      size = Size(barWidth, size.height),
      cornerRadius = radius,
    )
  }
}

@Composable
private fun PickerOptionTile(
  label: String,
  selected: Boolean,
  onClick: () -> Unit,
) {
  Surface(
    onClick = onClick,
    shape = MaterialTheme.shapes.medium,
    color = if (selected) MaterialTheme.colorScheme.primaryContainer
    else MaterialTheme.colorScheme.surfaceContainerHigh,
    contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
    else MaterialTheme.colorScheme.onSurface,
    modifier = Modifier.fillMaxWidth(),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 16.dp, vertical = 14.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = label,
        style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
      )
      if (selected) {
        Icon(Icons.Rounded.Check, contentDescription = "Selected", modifier = Modifier.size(18.dp))
      }
    }
  }
}

private fun normalizeGpuFreqMhz(raw: Long): Long = when {
  raw > 1_000_000L -> raw / 1_000_000L
  raw > 10_000L -> raw / 1_000L
  else -> raw
}

private fun formatGpuFreqNumber(raw: Long): String = "${normalizeGpuFreqMhz(raw)}"

private fun formatGpuFreq(raw: Long): String = "${formatGpuFreqNumber(raw)} MHz"
