package com.rdndds.pawman

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable
sealed interface PawmanTab : NavKey

@Serializable
data object MonitorRoute : PawmanTab

@Serializable
data object CpuGpuRoute : PawmanTab

@Serializable
data object FlasherRoute : PawmanTab

@Serializable
data object BackupRoute : PawmanTab

@Serializable
data object BatteryTipsRoute : PawmanTab

// Keep Main alias for template compatibility if referenced by tests
@Serializable
data object Main : NavKey
