package com.rdndds.pawman.feature.flasher

import android.app.Application
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.rdndds.pawman.core.root.RootShell
import com.rdndds.pawman.core.sysfs.HardwareDetectors
import com.rdndds.pawman.ui.components.SpringProgressBar
import com.rdndds.pawman.ui.theme.PawmanMotion
import java.io.File
import java.net.URL
import java.util.zip.ZipFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

enum class FlasherMode(val label: String) {
  MANUAL("Manual IMG / ZIP"),
  JSON_URL("JSON Kernel URL"),
}

@Serializable
data class KernelFeedRoot(
  val kernel: KernelFeedEntry? = null,
)

@Serializable
data class KernelFeedEntry(
  val name: String = "",
  val version: String = "",
  val link: String = "",
  val sha1: String = "",
)

@Immutable
data class FlasherUiState(
  val mode: FlasherMode = FlasherMode.MANUAL,
  val jsonUrl: String = "",
  val parsedFeed: KernelFeedEntry? = null,
  val isFlashing: Boolean = false,
  val rawLogLines: List<String> = emptyList(),
  val rebootCountdownSec: Int? = null,
)

internal fun formatReadableFlashLog(rawLines: List<String>): String {
  val out = StringBuilder()
  for (line in rawLines) {
    val trimmedStart = line.trimStart()
    when {
      trimmedStart == "ui_print" || trimmedStart == "ui_print " -> {
        // Omit empty recovery ui_print flush markers
      }
      trimmedStart.startsWith("ui_print ") -> {
        out.append(trimmedStart.removePrefix("ui_print ")).append('\n')
      }
      else -> {
        out.append(line).append('\n')
      }
    }
  }
  return out.toString().trimEnd('\n')
}

class FlasherViewModel(private val app: Application) : AndroidViewModel(app) {
  private val json = Json { ignoreUnknownKeys = true }
  private val _uiState = MutableStateFlow(FlasherUiState())
  val uiState: StateFlow<FlasherUiState> = _uiState.asStateFlow()
  private var rebootJob: Job? = null

  fun startRebootCountdown(seconds: Int = 5) {
    rebootJob?.cancel()
    rebootJob = viewModelScope.launch {
      for (sec in seconds downTo 1) {
        _uiState.update { it.copy(rebootCountdownSec = sec) }
        delay(1000L)
      }
      _uiState.update { it.copy(rebootCountdownSec = null) }
      rebootNow()
    }
  }

  fun cancelReboot() {
    if (rebootJob == null && _uiState.value.rebootCountdownSec == null) return
    rebootJob?.cancel()
    rebootJob = null
    _uiState.update { it.copy(rebootCountdownSec = null) }
    appendLog("Reboot cancelled.")
  }

  fun rebootNow() {
    rebootJob?.cancel()
    rebootJob = null
    _uiState.update { it.copy(rebootCountdownSec = null) }
    viewModelScope.launch {
      appendLog("Rebooting device...")
      RootShell.exec("svc power reboot || /system/bin/reboot || setprop sys.powerctl reboot")
    }
  }

  fun selectMode(mode: FlasherMode) {
    _uiState.update { it.copy(mode = mode) }
  }

  fun updateJsonUrl(url: String) {
    _uiState.update { it.copy(jsonUrl = url) }
  }

  private fun appendLog(line: String) {
    _uiState.update { it.copy(rawLogLines = (it.rawLogLines + line).takeLast(400)) }
  }

  fun flashSelectedUri(uri: Uri, rebootAfter: Boolean = false) {
    viewModelScope.launch {
      _uiState.update { it.copy(isFlashing = true, rawLogLines = listOf("Preparing file...")) }
      val tempFile = File(app.cacheDir, "pawman_flash_target")
      try {
        val copied = withContext(Dispatchers.IO) {
          runCatching {
            app.contentResolver.openInputStream(uri)?.use { input ->
              tempFile.outputStream().use { output -> input.copyTo(output) }
            }
            tempFile.exists() && tempFile.length() > 0L
          }.getOrDefault(false)
        }
        if (!copied) {
          appendLog("ERROR: Failed to read selected file.")
          return@launch
        }

        val isBootImg = withContext(Dispatchers.IO) {
          val header = ByteArray(8)
          tempFile.inputStream().use { it.read(header) }
          String(header, Charsets.US_ASCII) == "ANDROID!"
        }

        val ok = if (isBootImg) {
          val boot = HardwareDetectors.detectPartitions().firstOrNull { it.name == "boot" }
          if (boot == null) {
            appendLog("ERROR: Could not locate active boot partition.")
            false
          } else {
            appendLog("Detected ANDROID! boot image. Flashing to ${boot.blockDevice}...")
            val res = RootShell.execStreaming(
              "cat ${RootShell.quote(tempFile.absolutePath)} > ${RootShell.quote(boot.blockDevice)}",
            ) { appendLog(it) }
            appendLog(if (res.isSuccess) "SUCCESS: Boot image flashed." else "FAILED (exit ${res.code})")
            res.isSuccess
          }
        } else {
          flashAnyKernelZip(tempFile)
        }
        if (ok && rebootAfter) {
          appendLog("Flash complete. Starting 5s reboot countdown...")
          startRebootCountdown(5)
        }
      } finally {
        tempFile.delete()
        _uiState.update { it.copy(isFlashing = false) }
      }
    }
  }

  private suspend fun findBusybox(): String? {
    val res = RootShell.exec(
      "for b in /data/adb/magisk/busybox /data/adb/ksu/bin/busybox /data/adb/ap/bin/busybox /system/bin/busybox \$(which busybox 2>/dev/null); do " +
        "[ -x \"\$b\" ] && echo \"\$b\" && break; done",
    )
    return res.out.firstOrNull()?.trim().takeIf { !it.isNullOrEmpty() }
  }

  private suspend fun flashAnyKernelZip(zipFile: File): Boolean {
    val workDir = File(app.cacheDir, "pawman_ak3_${System.currentTimeMillis()}").apply { mkdirs() }
    val akHome = File(workDir, "anykernel").apply { mkdirs() }
    val tmpDir = File(workDir, "tmp").apply { mkdirs() }
    val updater = File(workDir, "update-binary")

    return try {
      val validated = withContext(Dispatchers.IO) {
        runCatching {
          ZipFile(zipFile).use { zip ->
            val akEntry = zip.getEntry("anykernel.sh")
            val binEntry = zip.getEntry("META-INF/com/google/android/update-binary")
            if (akEntry == null || akEntry.isDirectory || akEntry.size <= 0L) {
              return@runCatching "ERROR: Missing root anykernel.sh — not a valid AnyKernel3 ZIP."
            }
            if (binEntry == null || binEntry.isDirectory || binEntry.size <= 0L || binEntry.size > 2L * 1024L * 1024L) {
              return@runCatching "ERROR: Missing or invalid META-INF/com/google/android/update-binary."
            }
            zip.getInputStream(binEntry).use { input ->
              updater.outputStream().use { output -> input.copyTo(output) }
            }
            null
          }
        }.getOrElse { "ERROR: Invalid ZIP archive (${it.message})." }
      }
      if (validated != null) {
        appendLog(validated)
        return false
      }

      val busybox = findBusybox()
      if (busybox == null) {
        appendLog("ERROR: BusyBox not found (checked Magisk/KernelSU/APatch). Aborting to avoid mksh crash.")
        return false
      }
      appendLog("Using BusyBox: $busybox")
      appendLog("Executing AnyKernel3 update-binary in isolated AKHOME...")

      val qBb = RootShell.quote(busybox)
      val qUpd = RootShell.quote(updater.absolutePath)
      val qZip = RootShell.quote(zipFile.absolutePath)
      val qWork = RootShell.quote(workDir.absolutePath)
      val qAkHome = RootShell.quote(akHome.absolutePath)
      val qTmp = RootShell.quote(tmpDir.absolutePath)

      val cmd = "chmod 0755 $qUpd && cd $qWork && " +
        "ASH_STANDALONE=1 AKHOME=$qAkHome POSTINSTALL=$qWork TMPDIR=$qTmp " +
        "$qBb ash $qUpd 3 1 $qZip"
      val runRes = RootShell.execStreaming(cmd) { line -> appendLog(line) }
      appendLog(if (runRes.isSuccess) "SUCCESS: AnyKernel3 installer exited 0." else "FAILED (exit ${runRes.code})")
      runRes.isSuccess
    } finally {
      workDir.deleteRecursively()
    }
  }

  fun fetchJsonFeed() {
    val url = _uiState.value.jsonUrl.trim()
    if (url.isEmpty()) return
    viewModelScope.launch {
      _uiState.update { it.copy(isFlashing = true, rawLogLines = listOf("Fetching $url...")) }
      val entry = withContext(Dispatchers.IO) {
        runCatching {
          val text = URL(url).readText()
          json.decodeFromString<KernelFeedRoot>(text).kernel
        }.getOrNull()
      }
      if (entry != null) {
        appendLog("Loaded: ${entry.name} ${entry.version}")
        _uiState.update { it.copy(isFlashing = false, parsedFeed = entry) }
      } else {
        appendLog("ERROR: Failed to fetch or parse FKM-compatible JSON.")
        _uiState.update { it.copy(isFlashing = false) }
      }
    }
  }

  fun downloadAndFlashFeed(rebootAfter: Boolean = false) {
    val entry = _uiState.value.parsedFeed ?: return
    if (entry.link.isBlank()) return
    viewModelScope.launch {
      _uiState.update { it.copy(isFlashing = true, rawLogLines = listOf("Downloading ${entry.name} ${entry.version}...")) }
      val target = File(app.cacheDir, "pawman_feed_kernel.zip")
      try {
        val downloaded = withContext(Dispatchers.IO) {
          runCatching {
            URL(entry.link).openStream().use { input ->
              target.outputStream().use { output -> input.copyTo(output) }
            }
            target.exists() && target.length() > 0L
          }.getOrDefault(false)
        }
        if (!downloaded) {
          appendLog("ERROR: Download failed.")
          return@launch
        }
        if (entry.sha1.isNotBlank()) {
          appendLog("Verifying SHA-1...")
          val shaRes = RootShell.exec("sha1sum ${RootShell.quote(target.absolutePath)}")
          val actual = shaRes.out.firstOrNull()?.split(Regex("\\s+"))?.firstOrNull().orEmpty()
          if (!actual.equals(entry.sha1.trim(), ignoreCase = true)) {
            appendLog("ERROR: SHA-1 mismatch (expected ${entry.sha1}, got $actual)")
            return@launch
          }
          appendLog("SHA-1 verified.")
        }
        val ok = flashAnyKernelZip(target)
        if (ok && rebootAfter) {
          appendLog("Flash complete. Starting 5s reboot countdown...")
          startRebootCountdown(5)
        }
      } finally {
        target.delete()
        _uiState.update { it.copy(isFlashing = false) }
      }
    }
  }
}

@Composable
fun FlasherScreen(
  headerTrailing: @Composable () -> Unit,
  viewModel: FlasherViewModel = viewModel(),
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  var pendingUri by remember { mutableStateOf<Uri?>(null) }
  var confirmFeedFlash by remember { mutableStateOf(false) }
  var rebootAfterFlash by remember { mutableStateOf(false) }
  val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
    if (uri != null) {
      rebootAfterFlash = false
      pendingUri = uri
    }
  }

  DisposableEffect(Unit) {
    onDispose {
      viewModel.cancelReboot()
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
          text = "Flasher",
          style = MaterialTheme.typography.headlineLarge,
          fontWeight = FontWeight.Bold,
        )
        headerTrailing()
      }
    }

    item(key = "mode-selector") {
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
          FlasherMode.entries.forEach { m ->
            val selected = m == uiState.mode
            val bg by animateColorAsState(
              targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
              animationSpec = PawmanMotion.defaultEffects(),
              label = "flasher-seg-bg",
            )
            val fg by animateColorAsState(
              targetValue = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
              else MaterialTheme.colorScheme.onSurfaceVariant,
              animationSpec = PawmanMotion.defaultEffects(),
              label = "flasher-seg-fg",
            )
            Surface(
              onClick = { viewModel.selectMode(m) },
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
                  text = m.label,
                  style = MaterialTheme.typography.labelLarge,
                  fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                )
              }
            }
          }
        }
      }
    }

    item(key = "mode-card") {
      AnimatedContent(
        targetState = uiState.mode,
        transitionSpec = {
          val dir = if (targetState.ordinal > initialState.ordinal) 1 else -1
          (slideInHorizontally(PawmanMotion.fastSpatial()) { it / 6 * dir } +
            fadeIn(PawmanMotion.defaultEffects())) togetherWith
            (slideOutHorizontally(PawmanMotion.fastSpatial()) { -it / 6 * dir } +
              fadeOut(PawmanMotion.fastEffects()))
        },
        label = "flasher-mode-switch",
      ) { mode ->
        Surface(
          shape = MaterialTheme.shapes.large,
          color = MaterialTheme.colorScheme.surfaceContainer,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            if (mode == FlasherMode.MANUAL) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
              ) {
                Surface(
                  shape = CircleShape,
                  color = MaterialTheme.colorScheme.primaryContainer,
                  contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                  modifier = Modifier.size(40.dp),
                ) {
                  Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.SystemUpdate, contentDescription = null, modifier = Modifier.size(20.dp))
                  }
                }
                Column {
                  Text(
                    text = if (uiState.isFlashing) "Flashing in progress..." else "Manual Flasher",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                  )
                  Text(
                    text = "Isolated BusyBox ash + AKHOME or raw boot.img",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
              AnimatedVisibility(visible = uiState.isFlashing) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
              }
              Button(
                enabled = !uiState.isFlashing,
                onClick = { picker.launch(arrayOf("*/*")) },
                modifier = Modifier.fillMaxWidth(),
              ) {
                Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Choose Image or ZIP")
              }
            } else {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
              ) {
                Surface(
                  shape = CircleShape,
                  color = MaterialTheme.colorScheme.tertiaryContainer,
                  contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                  modifier = Modifier.size(40.dp),
                ) {
                  Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(20.dp))
                  }
                }
                Column {
                  Text(
                    text = "JSON Kernel Feed",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                  )
                  Text(
                    text = "FKM-compatible schema with SHA-1 verification",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
              OutlinedTextField(
                value = uiState.jsonUrl,
                onValueChange = viewModel::updateJsonUrl,
                label = { Text("https://.../kernel.json") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
              )
              uiState.parsedFeed?.let { feed ->
                Surface(
                  shape = MaterialTheme.shapes.medium,
                  color = MaterialTheme.colorScheme.surfaceContainerHigh,
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                      text = "${feed.name} ${feed.version}",
                      style = MaterialTheme.typography.titleSmall,
                      fontWeight = FontWeight.Bold,
                    )
                    if (feed.sha1.isNotEmpty()) {
                      Text(
                        text = "SHA-1: ${feed.sha1}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                      )
                    }
                  }
                }
              }
              AnimatedVisibility(visible = uiState.isFlashing) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
              }
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                  enabled = !uiState.isFlashing && uiState.jsonUrl.isNotBlank(),
                  onClick = viewModel::fetchJsonFeed,
                ) {
                  Text("Fetch Feed")
                }
                if (uiState.parsedFeed != null) {
                  Button(
                    enabled = !uiState.isFlashing,
                    onClick = {
                      rebootAfterFlash = false
                      confirmFeedFlash = true
                    },
                  ) {
                    Text("Download & Flash")
                  }
                }
              }
            }
          }
        }
      }
    }

    uiState.rebootCountdownSec?.let { sec ->
      item(key = "reboot-countdown") {
        Surface(
          shape = MaterialTheme.shapes.large,
          color = MaterialTheme.colorScheme.errorContainer,
          contentColor = MaterialTheme.colorScheme.onErrorContainer,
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
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Icon(Icons.Rounded.RestartAlt, contentDescription = null)
                Text(
                  text = "Rebooting in ${sec}s",
                  style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                  fontWeight = FontWeight.Bold,
                )
              }
              Text(
                text = "Tap Cancel to stay",
                style = MaterialTheme.typography.labelSmall,
              )
            }
            SpringProgressBar(
              progress = sec / 5f,
              trackColor = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.2f),
              barColor = MaterialTheme.colorScheme.error,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              FilledTonalButton(onClick = viewModel::cancelReboot) {
                Text("Cancel")
              }
              Button(
                onClick = viewModel::rebootNow,
                colors = ButtonDefaults.buttonColors(
                  containerColor = MaterialTheme.colorScheme.error,
                  contentColor = MaterialTheme.colorScheme.onError,
                ),
              ) {
                Text("Reboot Now")
              }
            }
          }
        }
      }
    }

    if (uiState.rawLogLines.isNotEmpty()) {
      item(key = "terminal-log") {
        val logText = remember(uiState.rawLogLines) {
          formatReadableFlashLog(uiState.rawLogLines)
        }
        Surface(
          shape = MaterialTheme.shapes.large,
          color = MaterialTheme.colorScheme.surfaceContainerHigh,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                Icon(
                  Icons.Rounded.Terminal,
                  contentDescription = null,
                  modifier = Modifier.size(16.dp),
                  tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                  text = "FLASHER OUTPUT",
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.primary,
                  fontWeight = FontWeight.SemiBold,
                )
              }
              Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                Text(
                  text = "${uiState.rawLogLines.size} lines",
                  style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
              }
            }
            val logScrollState = rememberScrollState()
            LaunchedEffect(logText) {
              logScrollState.animateScrollTo(logScrollState.maxValue)
            }
            Surface(
              shape = MaterialTheme.shapes.medium,
              color = MaterialTheme.colorScheme.surfaceContainerLowest,
              modifier = Modifier.fillMaxWidth(),
            ) {
              SelectionContainer {
                Text(
                  text = logText,
                  softWrap = true,
                  style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                  ),
                  color = MaterialTheme.colorScheme.onSurface,
                  modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 120.dp, max = 320.dp)
                    .padding(12.dp)
                    .verticalScroll(logScrollState),
                )
              }
            }
          }
        }
      }
    }
  }

  pendingUri?.let { uri ->
    AlertDialog(
      onDismissRequest = { pendingUri = null },
      title = { Text("Confirm Flash") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Text("Flash the selected file to your device? Make sure you have a boot backup first.")
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Checkbox(
              checked = rebootAfterFlash,
              onCheckedChange = { rebootAfterFlash = it },
            )
            Text(
              text = "Reboot automatically after flash",
              style = MaterialTheme.typography.bodyMedium,
            )
          }
        }
      },
      confirmButton = {
        Button(onClick = {
          viewModel.flashSelectedUri(uri, rebootAfter = rebootAfterFlash)
          pendingUri = null
        }) {
          Text("Flash")
        }
      },
      dismissButton = {
        TextButton(onClick = { pendingUri = null }) { Text("Cancel") }
      },
    )
  }

  if (confirmFeedFlash) {
    AlertDialog(
      onDismissRequest = { confirmFeedFlash = false },
      title = { Text("Download & Flash Kernel?") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Text("Download ${uiState.parsedFeed?.name} ${uiState.parsedFeed?.version}, verify SHA-1, and flash?")
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Checkbox(
              checked = rebootAfterFlash,
              onCheckedChange = { rebootAfterFlash = it },
            )
            Text(
              text = "Reboot automatically after flash",
              style = MaterialTheme.typography.bodyMedium,
            )
          }
        }
      },
      confirmButton = {
        Button(onClick = {
          viewModel.downloadAndFlashFeed(rebootAfter = rebootAfterFlash)
          confirmFeedFlash = false
        }) {
          Text("Flash")
        }
      },
      dismissButton = {
        TextButton(onClick = { confirmFeedFlash = false }) { Text("Cancel") }
      },
    )
  }
}
