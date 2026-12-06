package com.rdndds.pawman.feature.onboarding

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.rdndds.pawman.PawmanApp
import com.rdndds.pawman.RootStatus
import com.rdndds.pawman.ui.theme.PawmanMotion
import kotlinx.coroutines.delay

private enum class OnboardingStep(
  val code: String,
  val tag: String,
  val title: String,
  val subtitle: String,
) {
  WELCOME(
    code = "01",
    tag = "INIT",
    title = "Pawman",
    subtitle = "Direct sysfs control, live telemetry, and partition tools.",
  ),
  ROOT(
    code = "02",
    tag = "ROOT",
    title = "Root access",
    subtitle = "Pawman requires superuser access to read and tune your kernel.",
  ),
  SCAN(
    code = "03",
    tag = "PROBE",
    title = "Hardware",
    subtitle = "Detected CPU clusters, graphics stack, kernel, and memory.",
  ),
  READY(
    code = "04",
    tag = "READY",
    title = "System ready",
    subtitle = "Hardware profile cached. Ready for live tuning.",
  ),
}

private const val KEY_CORE_CHASSIS = "core-chassis"
private const val KEY_CORE_BADGE = "core-badge"
private const val KEY_SECONDARY_PANEL = "secondary-panel"

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun OnboardingScreen(
  onFinish: () -> Unit,
  viewModel: OnboardingViewModel = viewModel(),
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val rootStatus by PawmanApp.rootStatus.collectAsStateWithLifecycle()
  val haptic = LocalHapticFeedback.current

  var step by rememberSaveable { mutableStateOf(OnboardingStep.WELCOME) }

  BackHandler(enabled = step != OnboardingStep.WELCOME) {
    step = OnboardingStep.entries[step.ordinal - 1]
  }

  LaunchedEffect(step, rootStatus) {
    if (step == OnboardingStep.SCAN || step == OnboardingStep.READY) {
      viewModel.scanDevice(
        force = rootStatus == RootStatus.GRANTED && uiState.specs.any { it.value == "Read-Only" },
      )
    }
  }

  val boundsTransform = remember {
    BoundsTransform { _, _ -> PawmanMotion.defaultSpatial() }
  }

  Column(
    modifier = Modifier
      .fillMaxSize()
      .background(MaterialTheme.colorScheme.background)
      .statusBarsPadding()
      .navigationBarsPadding(),
  ) {
    // 1. Top Instrument Rail
    TopInstrumentRail(step = step)

    // 2. Editorial Header (left-aligned across all 4 steps)
    AnimatedContent(
      targetState = step,
      transitionSpec = {
        val forward = targetState.ordinal >= initialState.ordinal
        val dy = if (forward) 24 else -24
        (fadeIn(PawmanMotion.defaultEffects()) + slideInVertically(PawmanMotion.defaultSpatial()) { dy }) togetherWith
          (fadeOut(PawmanMotion.fastEffects()) + slideOutVertically(PawmanMotion.defaultSpatial()) { -dy })
      },
      label = "onboarding-header",
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 24.dp, vertical = 8.dp),
    ) { current ->
      Column {
        Text(
          text = current.title,
          style = MaterialTheme.typography.headlineLarge,
          fontWeight = FontWeight.Bold,
          maxLines = 1,
          color = MaterialTheme.colorScheme.onBackground,
        )
        Spacer(Modifier.height(6.dp))
        Text(
          text = current.subtitle,
          style = MaterialTheme.typography.bodyMedium,
          minLines = 2,
          maxLines = 2,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }

    Spacer(Modifier.height(16.dp))

    // 3. The Morphing Core Stage
    SharedTransitionLayout(
      modifier = Modifier
        .fillMaxWidth()
        .weight(1f),
    ) {
      AnimatedContent(
        targetState = step,
        transitionSpec = {
          fadeIn(PawmanMotion.defaultEffects()) togetherWith fadeOut(PawmanMotion.fastEffects())
        },
        label = "onboarding-stage",
        modifier = Modifier.fillMaxSize(),
      ) { currentStep ->
        Box(
          modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
        ) {
          when (currentStep) {
            OnboardingStep.WELCOME -> WelcomeStage(
              animatedVisibilityScope = this@AnimatedContent,
              boundsTransform = boundsTransform,
            )
            OnboardingStep.ROOT -> RootStage(
              rootStatus = rootStatus,
              onRetry = viewModel::requestRoot,
              animatedVisibilityScope = this@AnimatedContent,
              boundsTransform = boundsTransform,
            )
            OnboardingStep.SCAN -> ScanStage(
              uiState = uiState,
              onRescan = { viewModel.scanDevice(force = true) },
              animatedVisibilityScope = this@AnimatedContent,
              boundsTransform = boundsTransform,
            )
            OnboardingStep.READY -> ReadyStage(
              uiState = uiState,
              animatedVisibilityScope = this@AnimatedContent,
              boundsTransform = boundsTransform,
            )
          }
        }
      }
    }

    // 4. Bottom Tactile Action Bar
    BottomActionBar(
      step = step,
      rootStatus = rootStatus,
      onBack = {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        step = OnboardingStep.entries[(step.ordinal - 1).coerceAtLeast(0)]
      },
      onPrimary = {
        when (step) {
          OnboardingStep.ROOT -> {
            if (rootStatus == RootStatus.GRANTED) {
              haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
              step = OnboardingStep.SCAN
            } else {
              viewModel.requestRoot()
            }
          }
          OnboardingStep.READY -> {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onFinish()
          }
          else -> {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            step = OnboardingStep.entries[(step.ordinal + 1).coerceAtMost(OnboardingStep.entries.lastIndex)]
          }
        }
      },
    )
  }
}

@Composable
private fun TopInstrumentRail(
  step: OnboardingStep,
) {
  Column(
    modifier = Modifier
      .fillMaxWidth()
      .padding(horizontal = 24.dp, vertical = 12.dp),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .height(32.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = "${step.code} · ${step.tag}",
        style = MaterialTheme.typography.labelLarge,
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
      )
      Text(
        text = "${step.ordinal + 1} / ${OnboardingStep.entries.size}",
        style = MaterialTheme.typography.labelMedium,
        fontFamily = FontFamily.Monospace,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }

    Spacer(Modifier.height(10.dp))

    // 4-tick solid hardware progress bar
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      OnboardingStep.entries.forEach { s ->
        val active = s.ordinal <= step.ordinal
        val barColor by animateColorAsState(
          targetValue = if (active) {
            MaterialTheme.colorScheme.primary
          } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
          },
          animationSpec = PawmanMotion.defaultEffects(),
          label = "step-bar-${s.code}",
        )
        Box(
          modifier = Modifier
            .weight(1f)
            .height(4.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(barColor),
        )
      }
    }
  }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun SharedTransitionScope.WelcomeStage(
  animatedVisibilityScope: AnimatedVisibilityScope,
  boundsTransform: BoundsTransform,
) {
  Column(
    modifier = Modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    Surface(
      modifier = Modifier
        .fillMaxWidth()
        .sharedBounds(
          sharedContentState = rememberSharedContentState(KEY_CORE_CHASSIS),
          animatedVisibilityScope = animatedVisibilityScope,
          boundsTransform = boundsTransform,
          resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds,
        ),
      shape = RoundedCornerShape(28.dp),
      color = MaterialTheme.colorScheme.primaryContainer,
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "PAWMAN // SYSFS",
            style = MaterialTheme.typography.labelMedium,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f),
          )
          Text(
            text = "API ${Build.VERSION.SDK_INT} · ${Build.SUPPORTED_ABIS.firstOrNull().orEmpty()}",
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f),
          )
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(14.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Surface(
            modifier = Modifier
              .size(56.dp)
              .sharedElement(
                sharedContentState = rememberSharedContentState(KEY_CORE_BADGE),
                animatedVisibilityScope = animatedVisibilityScope,
                boundsTransform = boundsTransform,
              ),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
          ) {
            Box(contentAlignment = Alignment.Center) {
              Icon(
                imageVector = Icons.Rounded.Terminal,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp),
              )
            }
          }

          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}",
              style = MaterialTheme.typography.titleLarge,
              fontWeight = FontWeight.Bold,
              color = MaterialTheme.colorScheme.onPrimaryContainer,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text = "codename: ${Build.DEVICE} · Linux ${System.getProperty("os.version").orEmpty().substringBefore("-")}",
              style = MaterialTheme.typography.labelMedium,
              fontFamily = FontFamily.Monospace,
              color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f),
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
      }
    }

    // Secondary Panel -> Compact capabilities spec list (morphs into Diagnostic Strip on Step 2)
    Surface(
      modifier = Modifier
        .fillMaxWidth()
        .sharedBounds(
          sharedContentState = rememberSharedContentState(KEY_SECONDARY_PANEL),
          animatedVisibilityScope = animatedVisibilityScope,
          boundsTransform = boundsTransform,
          resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds,
        ),
      shape = RoundedCornerShape(20.dp),
      color = MaterialTheme.colorScheme.surfaceContainer,
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        WelcomeSpecRow("01", "Live Telemetry", "Per-core clocks, thermals, battery & RAM")
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
        WelcomeSpecRow("02", "CPU & GPU Tuning", "Cluster governors, freq caps & apply-on-boot")
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
        WelcomeSpecRow("03", "Flasher & Backups", "AnyKernel3 zips & MD5-verified partition dumps")
      }
    }
  }
}

@Composable
private fun WelcomeSpecRow(index: String, title: String, detail: String) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Text(
      text = index,
      style = MaterialTheme.typography.labelMedium,
      fontFamily = FontFamily.Monospace,
      fontWeight = FontWeight.Bold,
      color = MaterialTheme.colorScheme.primary,
    )
    Column(modifier = Modifier.weight(1f)) {
      Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Text(
        text = detail,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun SharedTransitionScope.RootStage(
  rootStatus: RootStatus,
  onRetry: () -> Unit,
  animatedVisibilityScope: AnimatedVisibilityScope,
  boundsTransform: BoundsTransform,
) {
  val haptic = LocalHapticFeedback.current
  val shakeOffset = remember { Animatable(0f) }

  LaunchedEffect(rootStatus) {
    when (rootStatus) {
      RootStatus.GRANTED -> haptic.performHapticFeedback(HapticFeedbackType.LongPress)
      RootStatus.DENIED -> {
        shakeOffset.snapTo(0f)
        shakeOffset.animateTo(
          targetValue = 0f,
          animationSpec = keyframes {
            durationMillis = 380
            -14f at 60
            14f at 130
            -8f at 210
            8f at 290
            0f at 380
          },
        )
      }
      RootStatus.CHECKING -> Unit
    }
  }

  val containerColor by animateColorAsState(
    targetValue = when (rootStatus) {
      RootStatus.GRANTED -> MaterialTheme.colorScheme.primaryContainer
      RootStatus.DENIED -> MaterialTheme.colorScheme.errorContainer
      RootStatus.CHECKING -> MaterialTheme.colorScheme.surfaceContainerHigh
    },
    animationSpec = PawmanMotion.defaultEffects(),
    label = "root-slab-bg",
  )

  val contentColor by animateColorAsState(
    targetValue = when (rootStatus) {
      RootStatus.GRANTED -> MaterialTheme.colorScheme.onPrimaryContainer
      RootStatus.DENIED -> MaterialTheme.colorScheme.onErrorContainer
      RootStatus.CHECKING -> MaterialTheme.colorScheme.onSurface
    },
    animationSpec = PawmanMotion.defaultEffects(),
    label = "root-slab-fg",
  )

  Column(
    modifier = Modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // Morphed Core Chassis -> Root Status Slab
    Surface(
      modifier = Modifier
        .fillMaxWidth()
        .height(112.dp)
        .graphicsLayer { translationX = shakeOffset.value }
        .sharedBounds(
          sharedContentState = rememberSharedContentState(KEY_CORE_CHASSIS),
          animatedVisibilityScope = animatedVisibilityScope,
          boundsTransform = boundsTransform,
          resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds,
        ),
      shape = RoundedCornerShape(24.dp),
      color = containerColor,
    ) {
      Row(
        modifier = Modifier
          .fillMaxSize()
          .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
      ) {
        Surface(
          modifier = Modifier
            .size(48.dp)
            .sharedElement(
              sharedContentState = rememberSharedContentState(KEY_CORE_BADGE),
              animatedVisibilityScope = animatedVisibilityScope,
              boundsTransform = boundsTransform,
            ),
          shape = RoundedCornerShape(16.dp),
          color = MaterialTheme.colorScheme.surface,
        ) {
          Box(contentAlignment = Alignment.Center) {
            AnimatedContent(
              targetState = rootStatus,
              transitionSpec = {
                (scaleIn(PawmanMotion.defaultSpatial()) + fadeIn()) togetherWith (scaleOut() + fadeOut())
              },
              label = "root-badge-icon",
            ) { status ->
              when (status) {
                RootStatus.CHECKING -> CircularProgressIndicator(
                  modifier = Modifier.size(22.dp),
                  strokeWidth = 2.5.dp,
                )
                RootStatus.GRANTED -> Icon(
                  imageVector = Icons.Rounded.VerifiedUser,
                  contentDescription = "Root granted",
                  tint = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(24.dp),
                )
                RootStatus.DENIED -> Icon(
                  imageVector = Icons.Rounded.WarningAmber,
                  contentDescription = "Root denied",
                  tint = MaterialTheme.colorScheme.error,
                  modifier = Modifier.size(24.dp),
                )
              }
            }
          }
        }

        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = when (rootStatus) {
              RootStatus.GRANTED -> "Superuser granted"
              RootStatus.DENIED -> "Root denied"
              RootStatus.CHECKING -> "Probing su..."
            },
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = contentColor,
          )
          Spacer(Modifier.height(2.dp))
          Text(
            text = when (rootStatus) {
              RootStatus.GRANTED -> "Full sysfs read/write enabled"
              RootStatus.DENIED -> "Grant in Magisk, KernelSU, or APatch"
              RootStatus.CHECKING -> "Waiting for root manager"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = contentColor.copy(alpha = 0.8f),
          )
        }
      }
    }

    // Secondary Panel -> What root is used for
    Surface(
      modifier = Modifier
        .fillMaxWidth()
        .sharedBounds(
          sharedContentState = rememberSharedContentState(KEY_SECONDARY_PANEL),
          animatedVisibilityScope = animatedVisibilityScope,
          boundsTransform = boundsTransform,
          resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds,
        ),
      shape = RoundedCornerShape(20.dp),
      color = MaterialTheme.colorScheme.surfaceContainer,
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Text(
          text = "REQUIRED ACCESS",
          style = MaterialTheme.typography.labelSmall,
          fontFamily = FontFamily.Monospace,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
          text = "• /sys/devices — CPU & GPU governors, clocks\n• /dev/block — boot & partition backups\n• AnyKernel3 — direct kernel zip flashing",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurface,
        )
        if (rootStatus == RootStatus.DENIED) {
          Spacer(Modifier.height(4.dp))
          OutlinedButton(
            onClick = onRetry,
            shape = RoundedCornerShape(12.dp),
          ) {
            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text("Retry su")
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun SharedTransitionScope.ScanStage(
  uiState: OnboardingUiState,
  onRescan: () -> Unit,
  animatedVisibilityScope: AnimatedVisibilityScope,
  boundsTransform: BoundsTransform,
) {
  Column(
    modifier = Modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // Morphed Core Chassis -> Compact Device Header Strip
    Surface(
      modifier = Modifier
        .fillMaxWidth()
        .height(72.dp)
        .sharedBounds(
          sharedContentState = rememberSharedContentState(KEY_CORE_CHASSIS),
          animatedVisibilityScope = animatedVisibilityScope,
          boundsTransform = boundsTransform,
          resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds,
        ),
      shape = RoundedCornerShape(20.dp),
      color = MaterialTheme.colorScheme.surfaceContainerHigh,
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
    ) {
      Row(
        modifier = Modifier
          .fillMaxSize()
          .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Surface(
          modifier = Modifier
            .size(40.dp)
            .sharedElement(
              sharedContentState = rememberSharedContentState(KEY_CORE_BADGE),
              animatedVisibilityScope = animatedVisibilityScope,
              boundsTransform = boundsTransform,
            ),
          shape = RoundedCornerShape(12.dp),
          color = MaterialTheme.colorScheme.primaryContainer,
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = Icons.Rounded.Memory,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(20.dp),
            )
          }
        }

        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = uiState.deviceName,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Text(
            text = "SYSFS TOPOLOGY",
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.primary,
          )
        }

        IconButton(onClick = onRescan, enabled = !uiState.isScanning) {
          Icon(Icons.Rounded.Refresh, contentDescription = "Rescan hardware")
        }
      }
    }

    // Morphed Secondary Panel -> 2x3 Hardware Spec Bento Grid
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .sharedBounds(
          sharedContentState = rememberSharedContentState(KEY_SECONDARY_PANEL),
          animatedVisibilityScope = animatedVisibilityScope,
          boundsTransform = boundsTransform,
          resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds,
        ),
    ) {
      if (uiState.isScanning && uiState.specs.isEmpty()) {
        Surface(
          modifier = Modifier
            .fillMaxWidth()
            .height(180.dp),
          shape = RoundedCornerShape(20.dp),
          color = MaterialTheme.colorScheme.surfaceContainer,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        ) {
          Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
          ) {
            CircularProgressIndicator(strokeWidth = 2.5.dp)
            Spacer(Modifier.height(12.dp))
            Text(
              text = "probing /sys/devices/system/cpu...",
              style = MaterialTheme.typography.labelMedium,
              fontFamily = FontFamily.Monospace,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      } else {
        val rows = uiState.specs.chunked(2)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          rows.forEachIndexed { rowIdx, pair ->
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              pair.forEachIndexed { colIdx, item ->
                StaggeredSpecTile(
                  item = item,
                  index = rowIdx * 2 + colIdx,
                  modifier = Modifier.weight(1f),
                )
              }
              if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
          }
        }
      }
    }
  }
}

@Composable
private fun StaggeredSpecTile(
  item: DeviceSpecItem,
  index: Int,
  modifier: Modifier = Modifier,
) {
  val anim = remember(item.id) { Animatable(0f) }
  LaunchedEffect(item.id) {
    delay(index * 45L)
    anim.animateTo(1f, animationSpec = PawmanMotion.fastSpatial())
  }

  Surface(
    modifier = modifier.graphicsLayer {
      val v = anim.value
      alpha = v.coerceIn(0f, 1f)
      scaleX = 0.92f + 0.08f * v
      scaleY = 0.92f + 0.08f * v
      translationY = (1f - v) * 20f
    },
    shape = RoundedCornerShape(18.dp),
    color = MaterialTheme.colorScheme.surfaceContainer,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
  ) {
    Column(modifier = Modifier.padding(14.dp)) {
      Text(
        text = item.label.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        fontFamily = FontFamily.Monospace,
        color = MaterialTheme.colorScheme.primary,
      )
      Spacer(Modifier.height(6.dp))
      Text(
        text = item.value,
        style = MaterialTheme.typography.titleMedium,
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Spacer(Modifier.height(2.dp))
      Text(
        text = item.detail,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun SharedTransitionScope.ReadyStage(
  uiState: OnboardingUiState,
  animatedVisibilityScope: AnimatedVisibilityScope,
  boundsTransform: BoundsTransform,
) {
  // Core Chassis -> Single Fused Manifest Card
  Surface(
    modifier = Modifier
      .fillMaxWidth()
      .sharedBounds(
        sharedContentState = rememberSharedContentState(KEY_CORE_CHASSIS),
        animatedVisibilityScope = animatedVisibilityScope,
        boundsTransform = boundsTransform,
        resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds,
      ),
    shape = RoundedCornerShape(28.dp),
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(20.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        Surface(
          modifier = Modifier
            .size(44.dp)
            .sharedElement(
              sharedContentState = rememberSharedContentState(KEY_CORE_BADGE),
              animatedVisibilityScope = animatedVisibilityScope,
              boundsTransform = boundsTransform,
            ),
          shape = RoundedCornerShape(14.dp),
          color = MaterialTheme.colorScheme.primaryContainer,
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = Icons.Rounded.Check,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.onPrimaryContainer,
              modifier = Modifier.size(22.dp),
            )
          }
        }

        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "DEVICE VERIFIED",
            style = MaterialTheme.typography.labelMedium,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
          )
          Text(
            text = uiState.deviceName,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }

      Spacer(Modifier.height(16.dp))
      HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
      Spacer(Modifier.height(14.dp))

      // Secondary Panel -> Key-value spec sheet of real scanned hardware
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .sharedBounds(
            sharedContentState = rememberSharedContentState(KEY_SECONDARY_PANEL),
            animatedVisibilityScope = animatedVisibilityScope,
            boundsTransform = boundsTransform,
            resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds,
          ),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        uiState.specs.forEach { spec ->
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = spec.label,
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
              text = spec.value,
              style = MaterialTheme.typography.bodyMedium,
              fontFamily = FontFamily.Monospace,
              fontWeight = FontWeight.Medium,
              color = MaterialTheme.colorScheme.onSurface,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun BottomActionBar(
  step: OnboardingStep,
  rootStatus: RootStatus,
  onBack: () -> Unit,
  onPrimary: () -> Unit,
) {
  val ctaCorner by animateDpAsState(
    targetValue = if (step == OnboardingStep.READY) 28.dp else 16.dp,
    animationSpec = PawmanMotion.defaultSpatial(),
    label = "cta-corner",
  )

  val primaryEnabled = step != OnboardingStep.ROOT || rootStatus != RootStatus.CHECKING

  Row(
    modifier = Modifier
      .fillMaxWidth()
      .padding(horizontal = 24.dp, vertical = 16.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    AnimatedVisibility(
      visible = step != OnboardingStep.WELCOME,
      enter = expandHorizontally(PawmanMotion.fastSpatial()) + fadeIn(PawmanMotion.defaultEffects()),
      exit = shrinkHorizontally(PawmanMotion.fastSpatial()) + fadeOut(PawmanMotion.fastEffects()),
    ) {
      FilledTonalIconButton(
        onClick = onBack,
        modifier = Modifier.size(52.dp),
        shape = RoundedCornerShape(16.dp),
      ) {
        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
      }
    }

    Button(
      onClick = onPrimary,
      enabled = primaryEnabled,
      modifier = Modifier
        .weight(1f)
        .height(52.dp),
      shape = RoundedCornerShape(ctaCorner),
      contentPadding = PaddingValues(horizontal = 20.dp),
      colors = ButtonDefaults.buttonColors(
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
      ),
    ) {
      val label = when {
        step == OnboardingStep.ROOT && rootStatus == RootStatus.CHECKING -> "Checking Root..."
        step == OnboardingStep.ROOT && rootStatus == RootStatus.DENIED -> "Grant Root"
        step == OnboardingStep.READY -> "Launch Pawman"
        else -> "Continue"
      }
      AnimatedContent(
        targetState = label,
        transitionSpec = {
          (slideInVertically { it / 2 } + fadeIn()) togetherWith
            (slideOutVertically { -it / 2 } + fadeOut()) using SizeTransform(clip = false)
        },
        label = "cta-label",
      ) { text ->
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
          )
          Icon(
            imageVector = if (step == OnboardingStep.READY) {
              Icons.Rounded.Terminal
            } else {
              Icons.AutoMirrored.Rounded.ArrowForward
            },
            contentDescription = null,
            modifier = Modifier.size(18.dp),
          )
        }
      }
    }
  }
}
