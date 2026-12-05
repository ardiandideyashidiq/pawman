package com.rdndds.pawman.feature.monitor

import android.app.Application
import android.content.Context
import android.os.PowerManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class MonitorViewModel(application: Application) : AndroidViewModel(application) {
  private val repository = MonitorRepository(application)
  private val powerManager = application.getSystemService(Context.POWER_SERVICE) as PowerManager

  private val _uiState = MutableStateFlow(MonitorUiState())
  val uiState: StateFlow<MonitorUiState> = _uiState.asStateFlow()

  private var pollingJob: Job? = null

  fun selectSection(section: MonitorSection) {
    if (_uiState.value.selectedSection == section) return
    _uiState.update { it.copy(selectedSection = section) }
    if (pollingJob?.isActive == true) {
      stopPolling()
      startPolling()
    }
  }

  fun startPolling() {
    if (pollingJob?.isActive == true) return
    _uiState.update { it.copy(isPolling = true) }
    pollingJob = viewModelScope.launch(Dispatchers.IO) {
      var tick = 0
      while (isActive) {
        if (powerManager.isInteractive) {
          val current = _uiState.value
          when (current.selectedSection) {
            MonitorSection.COMPUTE -> {
              val cpu = repository.sampleCpu(current.cpu.loadHistory)
              val gpu = repository.sampleGpu(current.gpu.loadHistory)
              val mem = repository.sampleMemory(current.memory.ramHistory)
              _uiState.update { it.copy(cpu = cpu, gpu = gpu, memory = mem) }
            }
            MonitorSection.POWER -> {
              val bat = repository.sampleBattery(current.battery.currentHistory)
              val thermal = if (tick % 2 == 0 || current.thermalZones.isEmpty()) {
                repository.sampleThermalZones()
              } else {
                current.thermalZones
              }
              _uiState.update { it.copy(battery = bat, thermalZones = thermal) }
            }
            MonitorSection.SYSTEM -> {
              val sys = repository.sampleSystem(current.system.loadHistory)
              val io = repository.sampleIo()
              val top = repository.sampleTopProcesses()
              _uiState.update { it.copy(system = sys, io = io, topProcesses = top) }
            }
          }
          tick++
        }
        delay(1000L)
      }
    }
  }

  fun stopPolling() {
    pollingJob?.cancel()
    pollingJob = null
    _uiState.update { it.copy(isPolling = false) }
  }
}
