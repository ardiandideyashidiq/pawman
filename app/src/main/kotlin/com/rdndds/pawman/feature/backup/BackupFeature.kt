package com.rdndds.pawman.feature.backup

import android.app.Application
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.rdndds.pawman.core.datastore.PawmanPreferences
import com.rdndds.pawman.core.diagnostics.HardwareDumpExporter
import com.rdndds.pawman.core.root.RootShell
import com.rdndds.pawman.core.sysfs.HardwareDetectors
import com.rdndds.pawman.core.sysfs.PartitionInfo
import com.rdndds.pawman.ui.components.PawmanToaster
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
data class BackupItem(
  val fileName: String,
  val filePath: String,
  val sizeMb: Float,
  val hasMd5: Boolean,
  val note: String,
  val partitionName: String,
  val lastModifiedMs: Long,
)

@Immutable
data class BackupUiState(
  val partitions: List<PartitionInfo> = emptyList(),
  val backups: List<BackupItem> = emptyList(),
  val isBusy: Boolean = false,
  val statusMessage: String? = null,
)

class BackupViewModel(application: Application) : AndroidViewModel(application) {
  private val prefs = PawmanPreferences(application)
  private val backupDir = File(
    application.getExternalFilesDir(null) ?: application.filesDir,
    "partition_backups",
  ).apply { mkdirs() }

  private val _uiState = MutableStateFlow(BackupUiState())
  val uiState: StateFlow<BackupUiState> = _uiState.asStateFlow()

  fun refresh() {
    viewModelScope.launch {
      val parts = HardwareDetectors.detectPartitions()
      val items = withContext(Dispatchers.IO) {
        backupDir.listFiles()
          ?.filter { it.isFile && !it.name.endsWith(".md5") }
          ?.sortedByDescending { it.lastModified() }
          ?.map { file ->
            val storedPart = prefs.getString("backup_part_${file.name}")
              ?.takeIf { it.isNotEmpty() }
              ?: inferPartitionName(file.name)
            BackupItem(
              fileName = file.name,
              filePath = file.absolutePath,
              sizeMb = file.length() / (1024f * 1024f),
              hasMd5 = File("${file.absolutePath}.md5").exists(),
              note = prefs.getBackupNote(file.name),
              partitionName = storedPart,
              lastModifiedMs = file.lastModified(),
            )
          }
          .orEmpty()
      }
      _uiState.update { it.copy(partitions = parts, backups = items) }
    }
  }

  private fun inferPartitionName(fileName: String): String {
    val lower = fileName.lowercase(Locale.US)
    return when {
      lower.startsWith("init_boot") -> "init_boot"
      lower.startsWith("vendor_boot") -> "vendor_boot"
      lower.startsWith("dtbo") -> "dtbo"
      lower.startsWith("dtb") -> "dtb"
      else -> "boot"
    }
  }

  fun backupPartition(partition: PartitionInfo, customName: String, note: String) {
    viewModelScope.launch {
      _uiState.update { it.copy(isBusy = true, statusMessage = "Backing up ${partition.name}...") }
      val ts = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
      val sanitized = customName.trim().replace(Regex("[^A-Za-z0-9._-]"), "_")
      val safeName = sanitized.ifEmpty { "${partition.name}${partition.slotSuffix}_$ts.img" }
        .let { if (it.endsWith(".img")) it else "$it.img" }
      val outFile = File(backupDir, safeName)
      val qDev = RootShell.quote(partition.blockDevice)
      val qOut = RootShell.quote(outFile.absolutePath)
      val qMd5 = RootShell.quote("${outFile.absolutePath}.md5")
      val res = RootShell.exec(
        "cat $qDev > $qOut && md5sum $qOut > $qMd5 && (chmod 0644 $qOut $qMd5 2>/dev/null || true)",
      )
      if (res.isSuccess && outFile.exists() && outFile.length() > 0L) {
        prefs.setString("backup_part_$safeName", partition.name)
        if (note.isNotBlank()) prefs.setBackupNote(safeName, note.trim())
        _uiState.update { it.copy(isBusy = false, statusMessage = "Saved $safeName") }
      } else {
        withContext(Dispatchers.IO) {
          outFile.delete()
          File("${outFile.absolutePath}.md5").delete()
        }
        _uiState.update { it.copy(isBusy = false, statusMessage = "Backup failed (root required)") }
      }
      refresh()
    }
  }

  fun restoreBackup(item: BackupItem) {
    viewModelScope.launch {
      val targetPart = _uiState.value.partitions.firstOrNull { it.name == item.partitionName }
      if (targetPart == null) {
        _uiState.update { it.copy(statusMessage = "Target partition '${item.partitionName}' not found") }
        return@launch
      }
      _uiState.update { it.copy(isBusy = true, statusMessage = "Verifying & restoring ${item.fileName}...") }

      val md5File = File("${item.filePath}.md5")
      if (md5File.exists()) {
        val expected = withContext(Dispatchers.IO) {
          md5File.readText().trim().split(Regex("\\s+")).firstOrNull().orEmpty()
        }
        val actualRes = RootShell.exec("md5sum ${RootShell.quote(item.filePath)}")
        val actual = actualRes.out.firstOrNull()?.trim()?.split(Regex("\\s+"))?.firstOrNull().orEmpty()
        if (expected.isNotEmpty() && !expected.equals(actual, ignoreCase = true)) {
          _uiState.update { it.copy(isBusy = false, statusMessage = "MD5 mismatch — restore aborted") }
          return@launch
        }
      }

      if (targetPart.name == "boot") {
        val magicOk = withContext(Dispatchers.IO) {
          runCatching {
            val header = ByteArray(8)
            File(item.filePath).inputStream().use { it.read(header) }
            String(header, Charsets.US_ASCII) == "ANDROID!"
          }.getOrDefault(false)
        }
        if (!magicOk) {
          _uiState.update { it.copy(isBusy = false, statusMessage = "Invalid boot image (missing ANDROID! magic)") }
          return@launch
        }
      }

      val res = RootShell.exec("cat ${RootShell.quote(item.filePath)} > ${RootShell.quote(targetPart.blockDevice)}")
      _uiState.update {
        it.copy(
          isBusy = false,
          statusMessage = if (res.isSuccess) "Restored ${item.fileName} to ${targetPart.name}${targetPart.slotSuffix}" else "Restore failed",
        )
      }
    }
  }

  fun deleteBackup(item: BackupItem) {
    viewModelScope.launch(Dispatchers.IO) {
      File(item.filePath).delete()
      File("${item.filePath}.md5").delete()
      prefs.setBackupNote(item.fileName, "")
      prefs.setString("backup_part_${item.fileName}", "")
      _uiState.update { it.copy(statusMessage = "Deleted ${item.fileName}") }
      refresh()
    }
  }

  fun exportBackup(item: BackupItem, targetUri: Uri) {
    viewModelScope.launch {
      _uiState.update { it.copy(isBusy = true) }
      val ok = withContext(Dispatchers.IO) {
        runCatching {
          val resolver = getApplication<Application>().contentResolver
          resolver.openOutputStream(targetUri)?.use { output ->
            File(item.filePath).inputStream().use { input ->
              input.copyTo(output)
            }
          } != null
        }.getOrDefault(false)
      }
      _uiState.update {
        it.copy(
          isBusy = false,
          statusMessage = if (ok) "Exported ${item.fileName}" else "Failed to export ${item.fileName}",
        )
      }
    }
  }

  fun exportHardwareConfig(targetUri: Uri) {
    viewModelScope.launch {
      _uiState.update { it.copy(isBusy = true) }
      val ok = withContext(Dispatchers.IO) {
        runCatching {
          val json = HardwareDumpExporter.collectJson()
          val resolver = getApplication<Application>().contentResolver
          resolver.openOutputStream(targetUri)?.use { output ->
            output.write(json.toByteArray(Charsets.UTF_8))
          } != null
        }.getOrDefault(false)
      }
      _uiState.update {
        it.copy(
          isBusy = false,
          statusMessage = if (ok) "Hardware config exported" else "Failed to export hardware config",
        )
      }
    }
  }

  fun clearStatusMessage() {
    _uiState.update { it.copy(statusMessage = null) }
  }
}

@Composable
fun BackupScreen(
  headerTrailing: @Composable () -> Unit,
  viewModel: BackupViewModel = viewModel(),
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  LifecycleStartEffect(Unit) {
    viewModel.refresh()
    onStopOrDispose {}
  }
  LaunchedEffect(uiState.statusMessage) {
    uiState.statusMessage?.let { msg ->
      PawmanToaster.show(
        msg,
        isError = msg.contains("fail", ignoreCase = true) ||
          msg.contains("invalid", ignoreCase = true) ||
          msg.contains("mismatch", ignoreCase = true) ||
          msg.contains("not found", ignoreCase = true),
      )
      viewModel.clearStatusMessage()
    }
  }
  var pendingPartition by remember { mutableStateOf<PartitionInfo?>(null) }
  var pendingRestore by remember { mutableStateOf<BackupItem?>(null) }
  var pendingDelete by remember { mutableStateOf<BackupItem?>(null) }
  var pendingExport by remember { mutableStateOf<BackupItem?>(null) }
  var backupName by remember { mutableStateOf("") }
  var backupNote by remember { mutableStateOf("") }
  val exportLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.CreateDocument("application/octet-stream"),
  ) { uri ->
    val target = pendingExport
    pendingExport = null
    if (uri != null && target != null) {
      viewModel.exportBackup(target, uri)
    }
  }
  val hwExportLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.CreateDocument("application/json"),
  ) { uri ->
    if (uri != null) {
      viewModel.exportHardwareConfig(uri)
    }
  }
  val dateFormat = remember { SimpleDateFormat("MMM d, yyyy · HH:mm", Locale.getDefault()) }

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
          text = "Backup Center",
          style = MaterialTheme.typography.headlineLarge,
          fontWeight = FontWeight.Bold,
        )
        headerTrailing()
      }
    }

    item(key = "partitions-card") {
      Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.padding(20.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Text(
            text = "Partitions",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
          )
          AnimatedVisibility(visible = uiState.isBusy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
          }
          if (uiState.partitions.isEmpty()) {
            Text(
              text = "No partitions detected. Root access is required to read block devices.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          uiState.partitions.forEach { part ->
            Surface(
              shape = MaterialTheme.shapes.medium,
              color = MaterialTheme.colorScheme.surfaceContainerHigh,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Surface(
                  shape = CircleShape,
                  color = MaterialTheme.colorScheme.secondaryContainer,
                  contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                  modifier = Modifier.size(34.dp),
                ) {
                  Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Storage, contentDescription = null, modifier = Modifier.size(16.dp))
                  }
                }
                Column(modifier = Modifier.weight(1f)) {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                  ) {
                    Text(
                      text = part.name,
                      style = MaterialTheme.typography.titleSmall,
                      fontWeight = FontWeight.SemiBold,
                    )
                    if (part.slotSuffix.isNotEmpty()) {
                      Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                        Text(
                          text = part.slotSuffix,
                          style = MaterialTheme.typography.labelSmall,
                          color = MaterialTheme.colorScheme.primary,
                          modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                      }
                    }
                  }
                  Text(
                    text = part.blockDevice,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
                FilledTonalButton(
                  enabled = !uiState.isBusy,
                  onClick = {
                    backupName = ""
                    backupNote = ""
                    pendingPartition = part
                  },
                ) {
                  Icon(Icons.Rounded.SaveAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(modifier = Modifier.width(6.dp))
                  Text("Backup")
                }
              }
            }
          }
        }
      }
    }

    item(key = "hw-export") {
      Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.padding(18.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Text(
            text = "HARDWARE CONFIG",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Text(
            text = "Export CPU, GPU, thermal, battery, and partition nodes as JSON for device support.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          FilledTonalButton(
            enabled = !uiState.isBusy,
            onClick = { hwExportLauncher.launch(HardwareDumpExporter.suggestedFileName()) },
            modifier = Modifier.fillMaxWidth(),
          ) {
            Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Export Hardware Config (.json)")
          }
        }
      }
    }

    if (uiState.backups.isEmpty()) {
      item(key = "empty-backups") {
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
            Icon(
              Icons.Rounded.Inventory2,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
              text = "No backups yet",
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.SemiBold,
            )
            Text(
              text = "Tap Backup on any partition above to create an MD5-verified image.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    }

    items(uiState.backups, key = { it.filePath }) { item ->
      Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.padding(20.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Row(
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
                Icon(Icons.Rounded.Description, contentDescription = null, modifier = Modifier.size(18.dp))
              }
            }
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = item.fileName,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              if (item.lastModifiedMs > 0L) {
                Text(
                  text = dateFormat.format(Date(item.lastModifiedMs)),
                  style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
              Text(
                text = item.partitionName,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
              )
            }
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
              Text(
                text = "${"%.1f".format(item.sizeMb)} MB",
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
              )
            }
            if (!item.hasMd5) {
              Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                  Icon(Icons.Rounded.WarningAmber, contentDescription = null, modifier = Modifier.size(12.dp))
                  Text(text = "No MD5", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                }
              }
            }
          }
          if (item.note.isNotEmpty()) {
            Surface(
              shape = MaterialTheme.shapes.small,
              color = MaterialTheme.colorScheme.surfaceContainerHigh,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text(
                text = item.note,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
              )
            }
          }
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            FilledTonalButton(
              enabled = !uiState.isBusy,
              onClick = { pendingRestore = item },
              modifier = Modifier.weight(1f),
              contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
            ) {
              Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("Restore", maxLines = 1)
            }
            FilledTonalButton(
              enabled = !uiState.isBusy,
              onClick = {
                pendingExport = item
                exportLauncher.launch(item.fileName)
              },
              modifier = Modifier.weight(1f),
              contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
            ) {
              Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("Save", maxLines = 1)
            }
            OutlinedButton(
              enabled = !uiState.isBusy,
              onClick = { pendingDelete = item },
              modifier = Modifier.weight(1f),
              contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
              colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) {
              Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("Delete", maxLines = 1)
            }
          }
        }
      }
    }
  }

  pendingPartition?.let { part ->
    AlertDialog(
      onDismissRequest = { pendingPartition = null },
      title = { Text("Backup ${part.name}${part.slotSuffix}") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          OutlinedTextField(
            value = backupName,
            onValueChange = { backupName = it },
            label = { Text("Backup name (optional)") },
            singleLine = true,
          )
          OutlinedTextField(
            value = backupNote,
            onValueChange = { backupNote = it },
            label = { Text("Note (optional)") },
          )
        }
      },
      confirmButton = {
        Button(
          onClick = {
            viewModel.backupPartition(part, backupName, backupNote)
            pendingPartition = null
          },
        ) {
          Text("Create Backup")
        }
      },
      dismissButton = {
        TextButton(onClick = { pendingPartition = null }) {
          Text("Cancel")
        }
      },
    )
  }

  pendingRestore?.let { item ->
    AlertDialog(
      onDismissRequest = { pendingRestore = null },
      title = { Text("Restore ${item.partitionName}?") },
      text = { Text("This will verify MD5 (if present) and overwrite the active '${item.partitionName}' partition with ${item.fileName}.") },
      confirmButton = {
        Button(onClick = { viewModel.restoreBackup(item); pendingRestore = null }) {
          Text("Restore")
        }
      },
      dismissButton = {
        TextButton(onClick = { pendingRestore = null }) { Text("Cancel") }
      },
    )
  }

  pendingDelete?.let { item ->
    AlertDialog(
      onDismissRequest = { pendingDelete = null },
      title = { Text("Delete backup?") },
      text = { Text("Permanently delete ${item.fileName} and its MD5 file?") },
      confirmButton = {
        Button(
          onClick = { viewModel.deleteBackup(item); pendingDelete = null },
          colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.error,
            contentColor = MaterialTheme.colorScheme.onError,
          ),
        ) {
          Text("Delete")
        }
      },
      dismissButton = {
        TextButton(onClick = { pendingDelete = null }) { Text("Cancel") }
      },
    )
  }
}
