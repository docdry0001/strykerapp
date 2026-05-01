# Wi‑Fi Modules Android App – PRD

## Overview
Native Android app (single Activity, Kotlin) for a **rooted device** that loads / unloads groups of Wi‑Fi kernel modules (`.ko` files located in `/vendor/lib/modules/`) via `su` + `insmod` / `rmmod`.

## Scope
Out of scope for the Expo/React Native preview environment. Delivered as a standalone Android Studio (Gradle) project under `/app/android-app/`.

## Features implemented
- **Single Activity** (`MainActivity`) with a `ConstraintLayout` + vertical `LinearLayout` of three Material `SwitchMaterial` widgets.
- **Radio‑button behaviour** across the three switches:
  - *Main Modules* → `SET_A`
  - *Backport Modules* → `SET_B`
  - *Unload All* → `NONE`
- **Active‑set tracker** (`enum ActiveSet { NONE, SET_A, SET_B }`) that drives transitions:
  1. Reverse‑order `rmmod` of the previously active set.
  2. Set‑specific pre‑unload commands (`rmmod mac80211` for Set A; `rmmod mac80211/qca6490/cfg80211` for Set B).
  3. In‑order `insmod` of the new set with absolute paths built from `MODULES_DIR`.
  4. Update tracker on success.
- **Unload All**: merges reverse(B) + reverse(A), dedup, runs `rmmod <name>` for each; ignores "module not loaded" errors.
- **Root execution** via `ProcessBuilder("su")`, commands written through `OutputStream`, per‑command stderr markers so failures can be attributed to a specific module (`"Failed to load ath10k_core"`).
- **Background work** on Kotlin Coroutines (`lifecycleScope` + `Dispatchers.IO`); UI blocked with indeterminate `ProgressBar`, switches disabled during execution.
- **Toast** feedback after each operation (success message or first failing module).
- **Root probe** on startup (`id` via `su`, expects `uid=0`); blocking `AlertDialog` + disabled switches when `su` is missing.
- **Re‑entry guard**: listeners are detached while switches are updated programmatically, and a `busy` flag rejects further taps mid‑operation.

## Module lists (exact)
- **Set A – Main Modules**: 44 entries, exact order preserved.
- **Set B – Backport Modules**: 67 entries, exact order preserved. `onmods.sh` excluded.

## Config
- `MainActivity.MODULES_DIR` = `"/vendor/lib/modules/"` (single constant).
- Package: `com.example.wifimodules`.
- `minSdk 24`, `targetSdk 34`, `compileSdk 34`, AGP 8.2.2, Kotlin 1.9.22.
- Dependencies: AndroidX AppCompat 1.7, Material 1.12.0, ConstraintLayout 2.1.4, Lifecycle 2.8.4, Coroutines 1.8.1.

## Project layout
```
android-app/
├── settings.gradle / build.gradle / gradle.properties
├── gradle/wrapper/gradle-wrapper.properties
└── app/
    ├── build.gradle / proguard-rules.pro
    └── src/main/
        ├── AndroidManifest.xml
        ├── java/com/example/wifimodules/MainActivity.kt
        └── res/{layout,values}/*
```

## Build & run
```bash
cd /app/android-app
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```
Approve the root prompt from the superuser manager (Magisk / KernelSU).

## Not implemented / out of scope
- Unit/instrumented tests (cannot run a rooted Android device inside the preview container).
- CI integration. The project is a standard Android Studio project and can be imported directly.
