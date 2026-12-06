package com.rdndds.pawman

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import com.rdndds.pawman.core.root.IRootFsService
import com.rdndds.pawman.core.root.PawmanRootService
import com.rdndds.pawman.core.root.RootShell
import com.topjohnwu.superuser.Shell
import com.topjohnwu.superuser.ipc.RootService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class RootStatus {
  CHECKING,
  GRANTED,
  DENIED,
}

class PawmanApp : Application() {
  private val rootServiceConnection = object : ServiceConnection {
    override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
      RootShell.attachRootService(IRootFsService.Stub.asInterface(service))
      _rootServiceBound.value = true
    }

    override fun onServiceDisconnected(name: ComponentName?) {
      RootShell.attachRootService(null)
      _rootServiceBound.value = false
    }
  }

  override fun onCreate() {
    super.onCreate()
    instance = this
    requestRoot()
  }

  fun requestRootInternal() {
    _rootStatus.value = RootStatus.CHECKING
    Shell.getShell { shell ->
      val granted = shell.isRoot
      _rootStatus.value = if (granted) RootStatus.GRANTED else RootStatus.DENIED
      if (granted && !_rootServiceBound.value) {
        RootService.bind(Intent(this, PawmanRootService::class.java), rootServiceConnection)
      }
    }
  }

  companion object {
    @Volatile
    private var instance: PawmanApp? = null

    private val _rootStatus = MutableStateFlow(RootStatus.CHECKING)
    val rootStatus: StateFlow<RootStatus> = _rootStatus.asStateFlow()

    private val _rootServiceBound = MutableStateFlow(false)
    val rootServiceBound: StateFlow<Boolean> = _rootServiceBound.asStateFlow()

    fun requestRoot() {
      instance?.requestRootInternal()
    }

    init {
      Shell.enableVerboseLogging = BuildConfig.DEBUG
      Shell.setDefaultBuilder(
        Shell.Builder.create()
          .setFlags(Shell.FLAG_MOUNT_MASTER)
          .setTimeout(10),
      )
    }
  }
}
