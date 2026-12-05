package com.rdndds.pawman.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rdndds.pawman.ui.theme.PawmanMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

@Immutable
data class SonnerToast(
  val id: Long,
  val message: String,
  val isError: Boolean = false,
)

object PawmanToaster {
  private val _current = MutableStateFlow<SonnerToast?>(null)
  val current: StateFlow<SonnerToast?> = _current.asStateFlow()

  fun show(message: String, isError: Boolean = false) {
    _current.value = SonnerToast(id = System.nanoTime(), message = message, isError = isError)
  }

  fun dismiss() {
    _current.value = null
  }
}

@Composable
fun PawmanSonnerHost(modifier: Modifier = Modifier) {
  val toast by PawmanToaster.current.collectAsStateWithLifecycle()
  var lastToast by remember { mutableStateOf<SonnerToast?>(null) }
  if (toast != null) lastToast = toast

  LaunchedEffect(toast?.id) {
    if (toast != null) {
      delay(2600L)
      PawmanToaster.dismiss()
    }
  }

  Box(
    modifier = modifier
      .fillMaxWidth()
      .statusBarsPadding()
      .padding(horizontal = 20.dp, vertical = 12.dp),
    contentAlignment = Alignment.TopCenter,
  ) {
    AnimatedVisibility(
      visible = toast != null,
      enter = slideInVertically(PawmanMotion.fastSpatial()) { -it } + fadeIn(PawmanMotion.defaultEffects()),
      exit = slideOutVertically(PawmanMotion.fastSpatial()) { -it } + fadeOut(PawmanMotion.fastEffects()),
    ) {
      val current = toast ?: lastToast ?: return@AnimatedVisibility
      val bg = if (current.isError) MaterialTheme.colorScheme.errorContainer
      else MaterialTheme.colorScheme.surfaceContainerHighest
      val fg = if (current.isError) MaterialTheme.colorScheme.onErrorContainer
      else MaterialTheme.colorScheme.onSurface
      val iconTint = if (current.isError) MaterialTheme.colorScheme.error
      else MaterialTheme.colorScheme.primary

      Surface(
        onClick = { PawmanToaster.dismiss() },
        shape = CircleShape,
        color = bg,
        contentColor = fg,
        tonalElevation = 6.dp,
        shadowElevation = 8.dp,
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Icon(
            imageVector = if (current.isError) Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircle,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(18.dp),
          )
          Text(
            text = current.message,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
    }
  }
}
