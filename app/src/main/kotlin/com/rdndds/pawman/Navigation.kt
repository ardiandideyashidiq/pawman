package com.rdndds.pawman

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import com.rdndds.pawman.feature.backup.BackupScreen
import com.rdndds.pawman.feature.batterytips.BatteryTipsScreen
import com.rdndds.pawman.feature.cpugpu.CpuGpuScreen
import com.rdndds.pawman.feature.flasher.FlasherScreen
import com.rdndds.pawman.feature.monitor.LiveMonitorScreen
import com.rdndds.pawman.ui.components.PawmanSonnerHost
import com.rdndds.pawman.ui.theme.PawmanMotion

private data class TabItem(
  val route: PawmanTab,
  val label: String,
  val icon: ImageVector,
)

private val TopLevelTabs = listOf(
  TabItem(MonitorRoute, "Monitor", Icons.Rounded.MonitorHeart),
  TabItem(CpuGpuRoute, "CPU/GPU", Icons.Rounded.Memory),
  TabItem(FlasherRoute, "Flasher", Icons.Rounded.Bolt),
  TabItem(BackupRoute, "Backup", Icons.Rounded.Backup),
  TabItem(BatteryTipsRoute, "Battery", Icons.Rounded.BatteryChargingFull),
)

@Composable
fun MainNavigation() {
  val backStack = rememberNavBackStack(MonitorRoute)
  val currentRoute = backStack.lastOrNull()
  val rootStatus by PawmanApp.rootStatus.collectAsStateWithLifecycle()
  var navVisible by remember { mutableStateOf(true) }
  val hideOffsetPx = with(LocalDensity.current) { 120.dp.toPx() }
  val navTranslationY by animateFloatAsState(
    targetValue = if (navVisible) 0f else hideOffsetPx,
    animationSpec = PawmanMotion.defaultSpatial(),
    label = "nav-autohide",
  )
  val nestedScrollConnection = remember {
    object : NestedScrollConnection {
      override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (available.y < -8f) navVisible = false
        else if (available.y > 8f) navVisible = true
        return Offset.Zero
      }
    }
  }

  Box(
    modifier = Modifier
      .fillMaxSize()
      .nestedScroll(nestedScrollConnection),
  ) {
    NavDisplay(
      backStack = backStack,
      onBack = {
        navVisible = true
        if (backStack.size > 1) backStack.removeLastOrNull()
      },
      entryProvider = entryProvider {
        entry<MonitorRoute> {
          LiveMonitorScreen(
            rootStatus = rootStatus,
            headerTrailing = {},
          )
        }
        entry<CpuGpuRoute> {
          CpuGpuScreen(headerTrailing = {})
        }
        entry<FlasherRoute> {
          FlasherScreen(headerTrailing = {})
        }
        entry<BackupRoute> {
          BackupScreen(headerTrailing = {})
        }
        entry<BatteryTipsRoute> {
          BatteryTipsScreen(headerTrailing = {})
        }
      },
    )

    PawmanSonnerHost(modifier = Modifier.align(Alignment.TopCenter))

    // Expressive floating pill dock with spring-animated active pill & auto-hide on scroll
    Surface(
      modifier = Modifier
        .align(Alignment.BottomCenter)
        .graphicsLayer { translationY = navTranslationY }
        .navigationBarsPadding()
        .padding(bottom = 16.dp),
      shape = RoundedCornerShape(32.dp),
      color = MaterialTheme.colorScheme.surfaceContainerHigh,
      tonalElevation = 6.dp,
      shadowElevation = 8.dp,
    ) {
      Row(
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        TopLevelTabs.forEach { tab ->
          val selected = currentRoute == tab.route
          val containerColor by animateColorAsState(
            targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0f),
            animationSpec = PawmanMotion.defaultEffects(),
            label = "tab-bg-${tab.label}",
          )
          val contentColor by animateColorAsState(
            targetValue = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
            else MaterialTheme.colorScheme.onSurfaceVariant,
            animationSpec = PawmanMotion.defaultEffects(),
            label = "tab-fg-${tab.label}",
          )
          val horizontalPad by animateDpAsState(
            targetValue = if (selected) 14.dp else 10.dp,
            animationSpec = PawmanMotion.fastSpatial(),
            label = "tab-pad-${tab.label}",
          )

          Surface(
            onClick = {
              navVisible = true
              if (!selected) {
                if (tab.route == MonitorRoute) {
                  while (backStack.size > 1) backStack.removeLastOrNull()
                } else {
                  backStack.remove(tab.route)
                  if (backStack.isEmpty()) backStack.add(MonitorRoute)
                  backStack.add(tab.route)
                }
              }
            },
            shape = RoundedCornerShape(24.dp),
            color = containerColor,
            contentColor = contentColor,
          ) {
            Row(
              modifier = Modifier
                .animateContentSize(animationSpec = PawmanMotion.defaultSpatial())
                .padding(horizontal = horizontalPad, vertical = 10.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Icon(imageVector = tab.icon, contentDescription = tab.label)
              if (selected) {
                Text(
                  text = tab.label,
                  style = MaterialTheme.typography.labelLarge,
                  fontWeight = FontWeight.SemiBold,
                )
              }
            }
          }
        }
      }
    }
  }
}
