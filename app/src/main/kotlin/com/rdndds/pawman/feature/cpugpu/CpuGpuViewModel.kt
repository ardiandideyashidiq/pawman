package com.rdndds.pawman.feature.cpugpu

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rdndds.pawman.core.datastore.PawmanPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class CpuGpuViewModel(application: Application) : AndroidViewModel(application) {
  private val prefs = PawmanPreferences(application)
  private val repository = CpuGpuRepository(prefs)

  private val _uiState = MutableStateFlow(CpuGpuUiState())
  val uiState: StateFlow<CpuGpuUiState> = _uiState.asStateFlow()

  init {
    refresh()
  }

  fun refresh() {
    viewModelScope.launch {
      _uiState.update { it.copy(isLoading = true) }
      val clusters = repository.loadClusters()
      val cores = repository.loadCoreStates(clusters)
      val gpu = repository.loadGpu()
      _uiState.update {
        it.copy(
          isLoading = false,
          clusters = clusters,
          cores = cores,
          selectedClusterIndex = it.selectedClusterIndex.coerceIn(0, (clusters.size - 1).coerceAtLeast(0)),
          gpu = gpu,
        )
      }
    }
  }

  fun selectCluster(index: Int) {
    _uiState.update { it.copy(selectedClusterIndex = index) }
  }

  fun setClusterMinFreq(clusterIndex: Int, khz: Long) {
    val state = _uiState.value.clusters.getOrNull(clusterIndex) ?: return
    val clamped = if (state.maxFreqKhz > 0L) khz.coerceAtMost(state.maxFreqKhz) else khz
    viewModelScope.launch {
      val ok = repository.setClusterMinFreq(state.cluster, clamped)
      if (ok) {
        if (state.applyOnBoot) {
          prefs.setClusterApplyOnBoot(state.cluster.id, true, clamped, state.maxFreqKhz, state.governor)
        }
        refresh()
      } else {
        _uiState.update { it.copy(statusMessage = "Failed to set min frequency (root required)") }
      }
    }
  }

  fun setClusterMaxFreq(clusterIndex: Int, khz: Long) {
    val state = _uiState.value.clusters.getOrNull(clusterIndex) ?: return
    viewModelScope.launch {
      if (state.minFreqKhz > khz) {
        repository.setClusterMinFreq(state.cluster, khz)
      }
      val ok = repository.setClusterMaxFreq(state.cluster, khz)
      if (ok) {
        prefs.setString("tip_cpu_underclock", "OFF")
        if (state.applyOnBoot) {
          prefs.setClusterApplyOnBoot(state.cluster.id, true, minOf(state.minFreqKhz, khz), khz, state.governor)
        }
        refresh()
      } else {
        _uiState.update { it.copy(statusMessage = "Failed to set max frequency (root required)") }
      }
    }
  }

  fun setClusterGovernor(clusterIndex: Int, governor: String) {
    val state = _uiState.value.clusters.getOrNull(clusterIndex) ?: return
    viewModelScope.launch {
      val ok = repository.setClusterGovernor(state.cluster, governor)
      if (ok) {
        if (state.applyOnBoot) {
          prefs.setClusterApplyOnBoot(state.cluster.id, true, state.minFreqKhz, state.maxFreqKhz, governor)
        }
        refresh()
      } else {
        _uiState.update { it.copy(statusMessage = "Failed to set governor (root required)") }
      }
    }
  }

  fun toggleClusterApplyOnBoot(clusterIndex: Int, enabled: Boolean) {
    val state = _uiState.value.clusters.getOrNull(clusterIndex) ?: return
    viewModelScope.launch {
      prefs.setClusterApplyOnBoot(state.cluster.id, enabled, state.minFreqKhz, state.maxFreqKhz, state.governor)
      _uiState.update { ui ->
        ui.copy(
          clusters = ui.clusters.mapIndexed { i, item ->
            if (i == clusterIndex) item.copy(applyOnBoot = enabled) else item
          },
        )
      }
    }
  }

  fun toggleCoreOnline(coreIndex: Int, online: Boolean) {
    if (coreIndex == 0) return
    viewModelScope.launch {
      val ok = repository.setCoreOnline(coreIndex, online)
      if (ok) {
        _uiState.update { ui ->
          ui.copy(
            cores = ui.cores.map { if (it.coreIndex == coreIndex) it.copy(online = online) else it },
            statusMessage = null,
          )
        }
      } else {
        _uiState.update { it.copy(statusMessage = "Failed to toggle CPU $coreIndex") }
      }
    }
  }

  fun setGpuMaxFreq(rawFreq: Long) {
    val gpu = _uiState.value.gpu
    viewModelScope.launch {
      val ok = repository.setGpuMaxFreq(gpu.info, rawFreq)
      if (ok) {
        prefs.setBoolean("tip_gpu_underclock", false)
        if (gpu.applyOnBoot) prefs.setGpuApplyOnBoot(true, rawFreq, gpu.rawGovernor)
        refresh()
      } else {
        _uiState.update { it.copy(statusMessage = "Failed to set GPU max frequency") }
      }
    }
  }

  fun setGpuGovernor(governor: String) {
    val gpu = _uiState.value.gpu
    viewModelScope.launch {
      val ok = repository.setGpuGovernor(gpu.info, governor)
      if (ok) {
        prefs.setBoolean("tip_gpu_underclock", false)
        if (gpu.applyOnBoot) prefs.setGpuApplyOnBoot(true, gpu.maxFreqRaw, governor)
        refresh()
      } else {
        _uiState.update { it.copy(statusMessage = "Failed to set GPU governor") }
      }
    }
  }

  fun toggleGpuApplyOnBoot(enabled: Boolean) {
    val gpu = _uiState.value.gpu
    viewModelScope.launch {
      prefs.setGpuApplyOnBoot(enabled, gpu.maxFreqRaw, gpu.rawGovernor)
      _uiState.update { it.copy(gpu = it.gpu.copy(applyOnBoot = enabled)) }
    }
  }

  fun clearStatusMessage() {
    _uiState.update { it.copy(statusMessage = null) }
  }
}
