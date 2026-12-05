package com.rdndds.pawman.ui.theme

import android.os.Build
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/**
 * Material 3 Expressive spring physics tokens.
 * Spatial springs use slight overshoot (dampingRatio < 1f) for organic motion;
 * Effects springs are critically damped (dampingRatio = 1f) for color/alpha changes.
 */
object PawmanMotion {
  fun <T> defaultSpatial(): SpringSpec<T> = spring(dampingRatio = 0.8f, stiffness = 380f)
  fun <T> fastSpatial(): SpringSpec<T> = spring(dampingRatio = 0.8f, stiffness = 800f)
  fun <T> slowSpatial(): SpringSpec<T> = spring(dampingRatio = 0.8f, stiffness = 200f)
  fun <T> defaultEffects(): SpringSpec<T> = spring(dampingRatio = 1.0f, stiffness = 1600f)
  fun <T> fastEffects(): SpringSpec<T> = spring(dampingRatio = 1.0f, stiffness = 3800f)
}

private val PawmanDarkColors = darkColorScheme(
  primary = Color(0xFF9BE7C4),
  onPrimary = Color(0xFF003824),
  primaryContainer = Color(0xFF14523A),
  onPrimaryContainer = Color(0xFFB7F3D8),
  secondary = Color(0xFFB5CCBE),
  onSecondary = Color(0xFF21352B),
  secondaryContainer = Color(0xFF374B41),
  onSecondaryContainer = Color(0xFFD1E8DA),
  tertiary = Color(0xFFA6CCE0),
  onTertiary = Color(0xFF0A3545),
  background = Color(0xFF0F1512),
  surface = Color(0xFF0F1512),
  surfaceContainer = Color(0xFF1A211E),
  surfaceContainerHigh = Color(0xFF252C28),
)

private val PawmanLightColors = lightColorScheme(
  primary = Color(0xFF186A4C),
  onPrimary = Color(0xFFFFFFFF),
  primaryContainer = Color(0xFFA4F2CC),
  onPrimaryContainer = Color(0xFF002114),
  secondary = Color(0xFF4D6357),
  onSecondary = Color(0xFFFFFFFF),
  secondaryContainer = Color(0xFFD0E8D9),
  onSecondaryContainer = Color(0xFF0A1F16),
  tertiary = Color(0xFF3E6374),
  onTertiary = Color(0xFFFFFFFF),
  background = Color(0xFFF5FBF6),
  surface = Color(0xFFF5FBF6),
  surfaceContainer = Color(0xFFE9F0EB),
  surfaceContainerHigh = Color(0xFFE3EAE5),
)

private val PawmanShapes = Shapes(
  extraSmall = RoundedCornerShape(8.dp),
  small = RoundedCornerShape(12.dp),
  medium = RoundedCornerShape(20.dp),
  large = RoundedCornerShape(28.dp),
  extraLarge = RoundedCornerShape(36.dp),
)

@Composable
fun PawmanTheme(
  darkTheme: Boolean = isSystemInDarkTheme(),
  dynamicColor: Boolean = true,
  content: @Composable () -> Unit,
) {
  val colorScheme = when {
    dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
      val context = LocalContext.current
      if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    }
    darkTheme -> PawmanDarkColors
    else -> PawmanLightColors
  }

  MaterialTheme(
    colorScheme = colorScheme,
    shapes = PawmanShapes,
    content = content,
  )
}
