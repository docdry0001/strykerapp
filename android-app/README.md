# Wi‑Fi Modules (Android)

Single-Activity Kotlin app that loads/unloads Wi‑Fi kernel module sets on a **rooted** device using `su` + `insmod`/`rmmod`.

## Requirements

- **Rooted Android device** with a working `su` binary (Magisk, KernelSU, etc.).
- Kernel `.ko` files deployed in `/vendor/lib/modules/` (configurable via `MainActivity.MODULES_DIR`).
- Android 7.0 (API 24) or higher.
- Android Studio Hedgehog (or newer) with Android Gradle Plugin 8.2+.

## How it works

Three Material `SwitchMaterial` widgets with **radio-button behaviour**:

| Switch            | State  | Action                                                                 |
| ----------------- | ------ | ---------------------------------------------------------------------- |
| Main Modules      | SET_A  | Unload previous set (reverse order) → `rmmod mac80211` → `insmod` Set A |
| Backport Modules  | SET_B  | Unload previous set (reverse order) → `rmmod mac80211/qca6490/cfg80211` → `insmod` Set B |
| Unload All        | NONE   | `rmmod` every module from both lists (reverse B + reverse A, deduped) |

- All root commands are executed on `Dispatchers.IO` via Kotlin Coroutines.
- UI is blocked and an indeterminate `ProgressBar` is shown while commands run.
- After each operation a `Toast` reports success or the first failing module.
- The `OnCheckedChangeListener` is temporarily detached when the switches are updated programmatically to prevent re-entry.
- If `su` is unavailable, a blocking dialog warns the user and the switches are disabled.

## Build & install

```bash
cd android-app
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

> The first run on device will trigger a root-permission prompt from your superuser manager (Magisk, KernelSU, etc.). Grant it.

## Project layout

```
android-app/
├── build.gradle                  # root Gradle config
├── settings.gradle
├── gradle.properties
├── gradle/wrapper/gradle-wrapper.properties
└── app/
    ├── build.gradle              # Kotlin + Android plugin + Material 1.12
    ├── proguard-rules.pro
    └── src/main/
        ├── AndroidManifest.xml
        ├── java/com/example/wifimodules/MainActivity.kt
        └── res/
            ├── layout/activity_main.xml
            └── values/{colors,strings,themes}.xml
```

## Changing the modules directory

Edit the single constant in `MainActivity.kt`:

```kotlin
companion object {
    const val MODULES_DIR = "/vendor/lib/modules/"
}
```

## Changing the module lists

`setA` and `setB` in `MainActivity.kt` hold the exact load order. Edit those lists directly; unload logic automatically reverses and deduplicates them.

## Notes

- `insmod` is called with the **absolute path** (`/vendor/lib/modules/<file>.ko`).
- `rmmod` is called with the module **name only** (no `.ko` extension).
- stderr is parsed per-command to identify the first failing module so the Toast can be specific (e.g. *"Failed to load ath10k_core"*).
- `onmods.sh` is intentionally excluded – it is a shell script, not a kernel module.
