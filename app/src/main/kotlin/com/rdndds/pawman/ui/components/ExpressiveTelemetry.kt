package com.rdndds.pawman.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rdndds.pawman.ui.theme.PawmanMotion

@Composable
fun BentoMetricCard(
  title: String,
  valueText: String,
  subtitle: String,
  modifier: Modifier = Modifier,
  expanded: Boolean = false,
  onClick: (() -> Unit)? = null,
  accentColor: Color = MaterialTheme.colorScheme.primary,
  headerTrailing: @Composable (() -> Unit)? = null,
  content: @Composable ColumnScope.() -> Unit = {},
) {
  val cornerRadius by animateDpAsState(
    targetValue = if (expanded) 20.dp else 28.dp,
    animationSpec = PawmanMotion.defaultSpatial(),
    label = "bento-corner",
  )
  val containerColor by animateColorAsState(
    targetValue = if (expanded) MaterialTheme.colorScheme.surfaceContainerHigh
    else MaterialTheme.colorScheme.surfaceContainer,
    animationSpec = PawmanMotion.defaultEffects(),
    label = "bento-bg",
  )

  val cardModifier = modifier
    .fillMaxWidth()
    .animateContentSize(animationSpec = PawmanMotion.defaultSpatial())

  val cardBody: @Composable () -> Unit = {
    Column(
      modifier = Modifier.padding(20.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = accentColor,
            fontWeight = FontWeight.SemiBold,
          )
          Text(
            text = valueText,
            style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
          )
        }
        headerTrailing?.invoke()
      }
      if (subtitle.isNotEmpty()) {
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      content()
    }
  }

  if (onClick != null) {
    Surface(
      onClick = onClick,
      shape = RoundedCornerShape(cornerRadius),
      color = containerColor,
      modifier = cardModifier,
      content = cardBody,
    )
  } else {
    Surface(
      shape = RoundedCornerShape(cornerRadius),
      color = containerColor,
      modifier = cardModifier,
      content = cardBody,
    )
  }
}

@Composable
fun SpringProgressBar(
  progress: Float,
  modifier: Modifier = Modifier,
  trackColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
  barColor: Color = MaterialTheme.colorScheme.primary,
) {
  val animatedProgress by animateFloatAsState(
    targetValue = progress.coerceIn(0f, 1f),
    animationSpec = PawmanMotion.fastSpatial(),
    label = "spring-bar",
  )

  Canvas(
    modifier = modifier
      .fillMaxWidth()
      .height(10.dp),
  ) {
    val radius = CornerRadius(size.height / 2f, size.height / 2f)
    drawRoundRect(color = trackColor, size = size, cornerRadius = radius)
    val fillWidth = (size.width * animatedProgress).coerceAtLeast(if (animatedProgress > 0f) size.height else 0f)
    if (fillWidth > 0f) {
      drawRoundRect(
        color = barColor,
        size = Size(fillWidth, size.height),
        cornerRadius = radius,
      )
    }
  }
}

@Composable
fun ExpressiveSparkline(
  samples: List<Float>,
  modifier: Modifier = Modifier,
  lineColor: Color = MaterialTheme.colorScheme.primary,
) {
  Spacer(
    modifier = modifier
      .fillMaxWidth()
      .height(56.dp)
      .drawWithCache {
        if (samples.size < 2) {
          onDrawBehind {}
        } else {
          val dotRadius = 4.dp.toPx()
          val usableWidth = (size.width - dotRadius * 2f).coerceAtLeast(1f)
          val stepX = usableWidth / (samples.size - 1).coerceAtLeast(1)
          val strokePath = Path()
          val fillPath = Path()
          val verticalPad = 4.dp.toPx()
          val usableHeight = (size.height - verticalPad * 2f).coerceAtLeast(1f)

          samples.forEachIndexed { index, raw ->
            val x = dotRadius + index * stepX
            val y = size.height - (raw.coerceIn(0f, 1f) * usableHeight) - verticalPad
            if (index == 0) {
              strokePath.moveTo(x, y)
              fillPath.moveTo(x, size.height)
              fillPath.lineTo(x, y)
            } else {
              strokePath.lineTo(x, y)
              fillPath.lineTo(x, y)
            }
          }
          val lastX = dotRadius + usableWidth
          fillPath.lineTo(lastX, size.height)
          fillPath.close()

          val gradient = Brush.verticalGradient(
            colors = listOf(lineColor.copy(alpha = 0.28f), Color.Transparent),
            startY = 0f,
            endY = size.height,
          )
          val stroke = Stroke(
            width = 2.5.dp.toPx(),
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
          )
          val lastY = size.height - (samples.last().coerceIn(0f, 1f) * usableHeight) - verticalPad

          onDrawBehind {
            drawPath(path = fillPath, brush = gradient)
            drawPath(path = strokePath, color = lineColor, style = stroke)
            drawCircle(color = lineColor, radius = dotRadius, center = Offset(lastX, lastY))
          }
        }
      },
  )
}

@Composable
fun <T> ExpressiveSegmentedRow(
  items: List<T>,
  selected: T,
  labelOf: (T) -> String,
  onSelect: (T) -> Unit,
  modifier: Modifier = Modifier,
) {
  Row(
    modifier = modifier
      .fillMaxWidth()
      .horizontalScroll(rememberScrollState()),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    items.forEach { item ->
      val isSelected = item == selected
      val bg by animateColorAsState(
        targetValue = if (isSelected) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surfaceContainer,
        animationSpec = PawmanMotion.defaultEffects(),
        label = "seg-bg",
      )
      val fg by animateColorAsState(
        targetValue = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer
        else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = PawmanMotion.defaultEffects(),
        label = "seg-fg",
      )
      Surface(
        onClick = { onSelect(item) },
        shape = RoundedCornerShape(50),
        color = bg,
        contentColor = fg,
      ) {
        Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
          Text(
            text = labelOf(item),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
          )
        }
      }
    }
  }
}
