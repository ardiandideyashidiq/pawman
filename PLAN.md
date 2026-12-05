# Pawman (`com.rdndds.pawman`) — Architecture & Implementation Plan

A modern Android kernel manager inspired by the reverse-engineered mechanics of Franco Kernel Manager (`docs/`), built from scratch with **Kotlin**, **Jetpack Compose**, **Navigation 3**, **libsu 6.0.0**, and **Material 3 Expressive** with spring physics.

---

## 1. Visual Identity & Material 3 Expressive Design System

Instead of FKM's legacy XML cards + navigation drawer, Pawman uses an expressive, tactile, telemetry-first Material 3 Expressive UI:

- **Theme**: `MaterialExpressiveTheme` (`@OptIn(ExperimentalMaterial3ExpressiveApi::class)`) with:
  - `motionScheme = MotionScheme.expressive()` — all spatial and effects transitions use spring physics (`defaultSpatialSpec()`, `fastSpatialSpec()`, `slowSpatialSpec()`, `defaultEffectsSpec()`).
  - **Dynamic Color** on Android 12+ (`dynamicDarkColorScheme` / `dynamicLightColorScheme`), with a high-contrast custom tonal palette fallback for Android 7–11.
  - **Emphasized Typography**: large tabular numerals (`fontFeatureSettings = "tnum"`) for live frequencies, temperatures, mA, and RAM usage so numbers never jitter during 250ms–1000ms ticks.
- **Navigation Shell (Navigation 3)**:
  - `NavDisplay` + `@Serializable` `NavKey` destinations with per-tab back stacks.
  - **`HorizontalFloatingToolbar`** (floating pill dock) for the 5 primary destinations: **Monitor**, **CPU/GPU**, **Flasher**, **Backup**, **Battery Tips**, paired with a spring-animated **`FloatingActionButtonMenu`** for context-aware quick actions.
- **Expressive Components & Spring Motion**:
  - **Expandable Telemetry Bento Cards**: `animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec())` + spring-animated corner radius morphing (`28.dp` ↔ `16.dp`) when expanding a card to inspect per-core frequencies or thermal zones.
  - **`ButtonGroup` (connected segmented pills)**: cluster switcher (Silver / Gold / Platinum), CPU underclock tiers (`25%` / `50%` / `75%`), Live Monitor sub-tabs, and Flasher source mode (ZIP / IMG / JSON URL).
  - **`SplitButton`**: primary action + dropdown menu (e.g., *Flash Now* ▾ *Flash & Reboot* / *Verify SHA-1 Only*; *Backup Boot* ▾ *Backup All Partitions*).
  - **Wavy `LoadingIndicator`**: active flashing, `cat` partition dumps, and initial root shell handshakes.
  - **Live Spring Gauges & Sparklines**: custom `Canvas` / `drawWithCache` + `Animatable` / `animateFloatAsState(motionScheme.fastSpatialSpec())` driven in the **draw phase** so 250ms–1000ms telemetry ticks do not trigger full-tree recompositions.

---

## 2. Dependencies & Project Setup (`pawman/`)

Update `settings.gradle.kts`, `gradle/libs.versions.toml`, and `app/build.gradle.kts`:

1. **SDK Alignment**: Adjust `compileSdk` / `targetSdk` in `app/build.gradle.kts` to an installed SDK (e.g., `36` if `platforms/android-37` is not installed).
2. **Repositories**: Add `maven { url = uri("https://jitpack.io") }` in `settings.gradle.kts`.
3. **Libraries**:
   - `com.github.topjohnwu.libsu:core:6.0.0` (root shell execution)
   - `com.github.topjohnwu.libsu:nio:6.0.0` (optional root filesystem access)
   - `androidx.compose.material:material-icons-extended` (icons)
   - `androidx.datastore:datastore-preferences` (settings, backup notes, set-on-boot config)
   - `androidx.work:work-runtime-ktx` (background flashing, partition backups, boot restoration)
   - `org.jetbrains.kotlinx:kotlinx-serialization-json` (JSON kernel feeds & Nav 3 keys)
4. **Application Class (`PawmanApp`)**:
   - Configure `Shell.setDefaultBuilder` with `Shell.FLAG_MOUNT_MASTER` and 10s timeout in `companion object { init { ... } }`.
   - Preload `Shell.getShell { ... }` asynchronously on startup.

---

## 3. Package Architecture

```text
com.rdndds.pawman/
├── PawmanApp.kt
├── core/
│   ├── root/           # RootShell (libsu wrapper, batched cat, chmod 0666/echo/0444 writer)
│   ├── sysfs/          # SysfsNode, ClusterDetector, GpuDetector, PartitionDetector
│   ├── datastore/      # PawmanPreferences (set-on-boot state, backup notes, flasher options)
│   └── boot/           # BootCompletedReceiver + BootRestoreWorker (WorkManager)
├── ui/
│   ├── theme/          # PawmanTheme (MaterialExpressiveTheme, MotionScheme.expressive())
│   ├── components/     # TelemetryBentoCard, SpringGauge, SparklineChart, TerminalSheet
│   └── navigation/     # PawmanNavKey, PawmanScaffold (HorizontalFloatingToolbar + NavDisplay)
└── feature/
    ├── monitor/        # Live Monitor (CPU, GPU, Memory/ZRAM, Battery, System + detail tabs)
    ├── cpugpu/         # CPU & GPU Manager (clusters, governors, tunables, GPU, voltages, stune)
    ├── flasher/        # Flasher (Manual IMG/ZIP, JSON URL feed, live terminal log)
    ├── backup/         # Backup Center (partition discovery, raw cat + md5, notes, restore)
    └── batterytips/    # Battery Life Tips (5 actionable cards + set-on-boot)
```

---

## 4. Feature Implementation Phases (Based on FKM Recon)

### Phase 1: Core Infrastructure (`core/`)
- **`RootShell`**: `suspend` wrapper over `libsu` `Shell.cmd(...)` on `Dispatchers.IO`, supporting:
  - Batched multi-file reads (`cat` with `---MARKER---` delimiters like FKM's `v3.a`) to minimize shell round-trips.
  - Safe sysfs writes (`chmod 0666 <path>; echo <val> > <path>; chmod 0444 <path>` with optional read-back verification).
  - Streaming line callbacks (`CallbackList<String>`) for live flasher `ui_print` output.
- **Hardware Detectors**:
  - `ClusterDetector`: parse `/sys/devices/system/cpu/cpu*/cpufreq/related_cpus` + `cpuinfo_max_freq` to group into Silver / Gold / Platinum clusters.
  - `GpuDetector`: probe KGSL/Adreno (`/sys/class/kgsl/kgsl-3d0/`), Devfreq/Mali, and Kirin paths.
  - `PartitionDetector`: A/B slot detection (`ro.build.ab_update`, `ro.boot.slot_suffix`) and block device resolution for `boot`, `vendor_boot`, `dtb`, `dtbo`.
- **Boot Restoration**: `RECEIVE_BOOT_COMPLETED` receiver enqueuing `BootRestoreWorker` to re-apply saved CPU/GPU settings and Battery Life Tips.

### Phase 2: Live Monitor (`feature/monitor/`)
- **Lifecycle & Screen-Off Gating**: Poll via Kotlin `Flow` + `repeatOnLifecycle(Lifecycle.State.STARTED)` and pause automatically when `!powerManager.isInteractive`.
- **Bento Dashboard + Detail Tabs** (`ButtonGroup` switcher):
  1. **CPU & GPU** (1000ms): per-core online/cur_freq/max_freq/governor + `/proc/stat` delta load + GPU load/freq/temp.
  2. **Memory** (250ms–1000ms): RAM via `ActivityManager.getMemoryInfo` (works non-root) + ZRAM (`/sys/block/zram0/initstate`, `/proc/swaps`, `free -m`).
  3. **Battery** (1000ms): `BatteryManager.BATTERY_PROPERTY_CURRENT_NOW` circular buffer sparkline, `ACTION_BATTERY_CHANGED` (level, temp, voltage, status), `dumpsys batterystats` health %, and root-gated USB voltage.
  4. **System**: `/proc/version`, `/proc/loadavg`, uptime vs deep sleep (`SystemClock`), `/proc/sys/kernel/random/entropy_avail`, WireGuard version, plus expandable detail sheets for **Thermal Zones** (5000ms), **I/O** (`/proc/diskstats`, 250ms), and **TopMon** (`/proc/[0-9]*/stat`).

### Phase 3: CPU & GPU Manager (`feature/cpugpu/`)
- **Cluster Tabs** (`ButtonGroup`): switch between detected CPU clusters with spring-animated content transitions (`AnimatedContent` + `defaultSpatialSpec()`).
- **Controls**:
  - Min/Max frequency pickers (from `scaling_available_frequencies`) with discrete spring sliders/bottom sheets.
  - Governor selector (`scaling_available_governors`) + dynamic **Governor Tunables** screen.
  - **GPU Card**: Min/Max freq or KGSL `max_pwrlevel`/`min_pwrlevel`, GPU governor, Adreno Boost / Idler / Throttling toggles when sysfs nodes exist.
  - **Per-setting "Apply on Boot" toggle** persisted in `DataStore`.

### Phase 4: Backup Center (`feature/backup/`)
- **Partition Discovery**: list detected `boot`, `vendor_boot`, `dtb`, `dtbo` partitions with active slot badge (`_a` / `_b`).
- **Backup Flow (`WorkManager`)**:
  - Dump raw partition via `cat <block_dev> > '<appExternalDir>/partition_backups/<name>.img'`, then generate `<name>.img.md5` via `md5sum`.
  - Store user notes in `DataStore` keyed by filename.
  - Show wavy `LoadingIndicator` while dumping.
- **Restore & Management**:
  - Direct **Restore** action (verifies `.md5` sidecar and `ANDROID!` header magic for boot images before writing via `cat`), rename/edit note, share, and delete.
  - **App Settings Backup & Restore**: export/import `DataStore` preferences JSON.

### Phase 5: Flasher (`feature/flasher/`)
- **Manual Flasher (`WorkManager`)**:
  - File picker (SAF) for `.img` (validates `ANDROID!` magic → flashes to active `boot` partition) and `.zip` (AnyKernel3 / recovery ZIP via bundled `busybox` + `update-binary` runner with live `ui_print` streaming into an expressive bottom-sheet terminal).
- **JSON Kernel Feed**:
  - Import custom JSON URL (FKM schema compatible), fetch metadata, verify `sha1sum` after download, and flash via `SplitButton` (*Flash* / *Flash & Reboot*).

### Phase 6: Battery Life Tips (`feature/batterytips/`)
- 5 expressive interactive cards with spring-animated toggle/tier states and "Apply on Boot" switches:
  1. **Underclock CPU**: `ButtonGroup` (`Off` / `25%` / `50%` / `75%`) scaling per-cluster `scaling_max_freq`.
  2. **Underclock GPU**: switch GPU governor to `powersave` or cap KGSL `max_pwrlevel` (gated by `GpuDetector`).
  3. **Power-Saving Profile**: toggle `settings put global low_power 1/0` and optional `/init.performance_profiles.rc` profile if present.
  4. **Auto-Sync**: non-root `ContentResolver.setMasterSyncAutomatically(...)` + shortcut to `ACTION_SYNC_SETTINGS`.
  5. **Background / Doze Quick Actions**: quick shortcut to battery optimization / standby settings.

---

## 5. Verification Strategy
- **Unit Tests**: sysfs parser tests (`/proc/stat` delta math, cluster grouping, `free -m` / `md5sum` / `ANDROID!` header parsing, JSON kernel feed schema).
- **Compose UI Tests**: test `ButtonGroup` selection, expandable card spring states, and empty/non-root fallback states with `createComposeRule()`.
- **Build & Device Check**: `./gradlew assembleDebug` and verify on device/emulator (both non-root graceful degradation and rooted sysfs reads).
