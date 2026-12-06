# Pawman — agent notes

Single-module Android app (`:app`, `com.rdndds.pawman`): Jetpack Compose + Navigation 3 + libsu root shell. There is no README; `PLAN.md` is a design plan, not ground truth — it references a `docs/` FKM recon folder and a `MaterialExpressiveTheme`/`MotionScheme` that do not exist in the code. Trust the source.

## Build & verify

- Use the wrapper (`./gradlew`, Gradle 9.1.0), not a global Gradle. AGP 9.0.1, Kotlin 2.3.20, JDK **17** toolchain (`kotlin { jvmToolchain(17) }`) auto-provisioned via the foojay plugin in `settings.gradle.kts`; CI uses Temurin 17. The machine's default JDK 21 is fine because the toolchain is pinned.
- CI/nightly exact command: `./gradlew testDebugUnitTest assembleRelease --no-daemon`. Prefer `testDebugUnitTest` over `test` for CI parity (`test` also runs release variants).
- Focused test (verified): `./gradlew :app:testDebugUnitTest --tests "com.rdndds.pawman.core.root.RootShellQuoteTest" --no-daemon`. Unit tests live in `app/src/test/kotlin` (6 classes: `RootShellQuoteTest`, `HardwareDetectorsTest`, `GpuControlTest`, `HardwareDumpExporterTest`, `KernelFeedParsingTest`, `MonitorModelsTest`). No `androidTest` sources exist despite the dependencies — `connectedAndroidTest` verifies nothing today.
- `gradle.properties` enables build cache and configuration cache. If build-script changes behave strangely, retry with `--no-configuration-cache`.
- `compileSdk`/`targetSdk` = 37, `minSdk` = 24. AGP 9.0.1 prints "tested up to compile SDK version 36.1" on every build — an expected warning, not a failure (`android.suppressUnsupportedCompileSdk=37.0` would silence it).
- Release is minified/shrunk and signed with the **debug keystore** (`signingConfig = signingConfigs.getByName("debug")`) — intentional so nightly can publish without a release keystore. When adding `@Serializable` models, Nav3 route keys, or AIDL/root classes, update `app/proguard-rules.pro` keep rules too.
- `settings.gradle.kts` uses `RepositoriesMode.FAIL_ON_PROJECT_REPOS` and JitPack (libsu comes from there). Add dependencies to `gradle/libs.versions.toml`, not a module-level `repositories {}` block.

## Runtime wiring (read these files first)

- `PawmanApp` is the root gate: companion `init` configures libsu (`FLAG_MOUNT_MASTER`, 10s timeout); `onCreate` checks `Shell.getShell().isRoot`, binds `PawmanRootService` (AIDL) on grant, and exposes `rootStatus: StateFlow<RootStatus>` globally. `MainNavigation` collects it.
- Two root paths: when the AIDL service is bound, `RootShell` uses `IRootFsService` (uid 0, direct `File`/`Os.chmod`, no fork+exec); otherwise it falls back to `Shell.cmd`. Always pass paths/values through `RootShell.quote()` when building shell commands — `RootShellQuoteTest` exists precisely for injection safety. AIDL contract: `app/src/main/aidl/com/rdndds/pawman/core/root/IRootFsService.aidl` (AIDL is enabled via `buildFeatures.aidl`).
- Navigation 3: `@Serializable data object` routes in `NavigationKeys.kt`; one persistent `backStack` in `Navigation.kt`. Tab clicks remove/re-add the target route to preserve per-tab history and `onBack` only pops (never exits the app). Do not "simplify" this — it was an explicit bug fix.
- One-shot user messages go through `PawmanToaster.show(...)`, rendered by `PawmanSonnerHost` at the top of `MainNavigation` — not a Snackbar host.
- Theme is `PawmanTheme` wrapping plain `MaterialTheme` with `PawmanMotion` spring specs (spatial springs overshoot at damping 0.8; effects critically damped at 1.0).
- Monitor polling: `MonitorViewModel` runs a 1000ms `while (isActive)` loop on `Dispatchers.IO`, skips ticks when `!powerManager.isInteractive`, and restarts on section change. It does **not** use `repeatOnLifecycle`, despite `PLAN.md`.
- Settings: `PawmanPreferences` (DataStore `pawman_prefs`) uses string keys like `cpu_boot_<id>`, `gpu_boot`, `tip_cpu_underclock`, `backup_note_<file>`. `BootRestoreWorker` reads the same keys — change both sides together.
- Boot: `BootCompletedReceiver` → WorkManager unique work `pawman_boot_restore` (`ExistingWorkPolicy.KEEP`) → `BootRestoreWorker`, which retries up to 3 times until root is available.
- Backups live in app-external `partition_backups/` with `.md5` sidecars; partition names/notes are persisted in DataStore by filename.
- `app/src/main/kotlin/com/rdndds/pawman/data/DataRepository.kt` is an unused template stub — not the app's data layer.

## Release flow

- `main` is the only branch. Every push runs CI (unit tests + release APK artifact) and the Nightly workflow, which force-updates the `nightly` tag and publishes a prerelease with the APK and its sha256. Do not hand-cut releases.
