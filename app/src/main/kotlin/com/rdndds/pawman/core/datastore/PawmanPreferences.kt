package com.rdndds.pawman.core.datastore

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.pawmanDataStore by preferencesDataStore(name = "pawman_prefs")

class PawmanPreferences(private val context: Context) {
  fun clusterApplyOnBootFlow(clusterId: Int): Flow<Boolean> =
    context.pawmanDataStore.data.map { it[booleanPreferencesKey("cpu_boot_$clusterId")] ?: false }

  suspend fun setClusterApplyOnBoot(clusterId: Int, enabled: Boolean, minKhz: Long?, maxKhz: Long?, governor: String?) {
    context.pawmanDataStore.edit { prefs ->
      prefs[booleanPreferencesKey("cpu_boot_$clusterId")] = enabled
      if (enabled) {
        minKhz?.let { prefs[stringPreferencesKey("cpu_min_$clusterId")] = it.toString() }
        maxKhz?.let { prefs[stringPreferencesKey("cpu_max_$clusterId")] = it.toString() }
        governor?.let { prefs[stringPreferencesKey("cpu_gov_$clusterId")] = it }
      }
    }
  }

  fun gpuApplyOnBootFlow(): Flow<Boolean> =
    context.pawmanDataStore.data.map { it[booleanPreferencesKey("gpu_boot")] ?: false }

  suspend fun setGpuApplyOnBoot(enabled: Boolean, maxFreq: Long?, governor: String?) {
    context.pawmanDataStore.edit { prefs ->
      prefs[booleanPreferencesKey("gpu_boot")] = enabled
      if (enabled) {
        maxFreq?.let { prefs[stringPreferencesKey("gpu_max")] = it.toString() }
        governor?.let { prefs[stringPreferencesKey("gpu_gov")] = it }
      }
    }
  }

  suspend fun getBackupNote(fileName: String): String =
    context.pawmanDataStore.data.first()[stringPreferencesKey("backup_note_$fileName")].orEmpty()

  suspend fun setBackupNote(fileName: String, note: String) {
    context.pawmanDataStore.edit { prefs ->
      prefs[stringPreferencesKey("backup_note_$fileName")] = note
    }
  }

  fun onboardingCompletedFlow(): Flow<Boolean> =
    context.pawmanDataStore.data.map { it[booleanPreferencesKey("onboarding_completed")] ?: false }

  suspend fun setOnboardingCompleted(completed: Boolean) {
    context.pawmanDataStore.edit { it[booleanPreferencesKey("onboarding_completed")] = completed }
  }

  fun monitorNotificationEnabledFlow(): Flow<Boolean> =
    context.pawmanDataStore.data.map { it[booleanPreferencesKey("monitor_notif_enabled")] ?: false }

  suspend fun setMonitorNotificationEnabled(enabled: Boolean) {
    context.pawmanDataStore.edit { it[booleanPreferencesKey("monitor_notif_enabled")] = enabled }
  }

  suspend fun setBoolean(key: String, value: Boolean) {
    context.pawmanDataStore.edit { it[booleanPreferencesKey(key)] = value }
  }

  suspend fun getBoolean(key: String, default: Boolean = false): Boolean =
    context.pawmanDataStore.data.first()[booleanPreferencesKey(key)] ?: default

  suspend fun getString(key: String): String? =
    context.pawmanDataStore.data.first()[stringPreferencesKey(key)]

  suspend fun setString(key: String, value: String) {
    context.pawmanDataStore.edit { it[stringPreferencesKey(key)] = value }
  }
}
