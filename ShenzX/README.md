# Shenzo X — Offset Finder Pro

Purple-themed Android app for auto-finding and runtime-injecting FF Max offsets.
Root required for runtime inject. Scan works without root (reads APK files only).

## Project Structure
```
ShenzX/
├── app/src/main/
│   ├── java/com/shenzox/finder/
│   │   ├── ui/            SplashActivity, MainActivity, OffsetResultActivity
│   │   ├── scanner/       Il2CppScanner, ApkExtractor
│   │   ├── injector/      RuntimeInjector
│   │   └── utils/         RootChecker, OffsetResult (data models)
│   └── res/               layouts, drawables, animations, values
├── build.gradle
└── settings.gradle
```

## Build Instructions
1. Open in Android Studio Hedgehog (2023.1.1) or newer
2. File → Open → select the ShenzX folder
3. Wait for Gradle sync
4. Build → Make Project
5. Run on rooted Android device or emulator

## Requirements
- Android Studio with Android SDK 34
- Android device: API 26+ (Android 8+)
- Root: required for runtime inject (Magisk recommended)
- FF Max APK: auto-detected if installed, or select manually

## What the app does
1. **Auto-detect** FF Max APK on device
2. **Extract** libil2cpp.so + global-metadata.dat
3. **Scan** IL2CPP metadata for known field names (headshot, body, HP, position)
4. **Display** found offsets with hex values + source info
5. **Download** offsets as JSON file
6. **Inject** at runtime via /proc/<pid>/mem (root required)

## Offset scan recipe (if auto-scan misses some)
- Extract libil2cpp.so from FF Max APK manually
- Open in IDA Pro / Binary Ninja / Ghidra
- Search string table for target field names
- Note xref → extract field offset from surrounding LDR instruction
- Add AOB pattern to Il2CppScanner.aobPatterns

## Notes
- All offsets are sourced from actual binary — nothing hardcoded
- UNSET values are explicitly labeled and feature-gated
- Patch values (headshot multiplier etc.) need in-game tuning
