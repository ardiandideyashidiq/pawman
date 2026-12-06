package com.rdndds.pawman

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rdndds.pawman.core.datastore.PawmanPreferences
import com.rdndds.pawman.feature.onboarding.OnboardingScreen
import com.rdndds.pawman.ui.theme.PawmanTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)

    enableEdgeToEdge()
    setContent {
      PawmanTheme {
        val prefs = remember { PawmanPreferences(applicationContext) }
        val onboardingDone by prefs.onboardingCompletedFlow().collectAsStateWithLifecycle(initialValue = null)
        val scope = rememberCoroutineScope()

        Surface(
          modifier = Modifier.fillMaxSize(),
          color = MaterialTheme.colorScheme.background,
        ) {
          Crossfade(targetState = onboardingDone, label = "root-onboarding-gate") { done ->
            when (done) {
              null -> Unit
              false -> OnboardingScreen(
                onFinish = {
                  scope.launch { prefs.setOnboardingCompleted(true) }
                },
              )
              true -> MainNavigation()
            }
          }
        }
      }
    }
  }
}
