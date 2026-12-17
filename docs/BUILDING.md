# Build guide

## Toolchain

- JDK 17
- Android SDK platform 35 (`build-tools;35.0.0`)
- Android NDK `28.2.13676358`
- CMake `3.22.1`
- Included Gradle `8.11.1` wrapper

`settings.gradle.kts` sets `rootProject.name = "MindMylo"` and includes `:whisper`. The application module builds `com.filmowca.mindmylo` (`MindMylo-debug.apk` / `MindMylo-release.apk`) with Kotlin 2.1.0, Android Gradle Plugin 8.7.3 and Jetpack Compose Material 3, while keeping the internal Kotlin/JNI namespace `com.craft.capturespace` so C++ JNI symbols match `llama_jni.cpp` and `whisper_jni.cpp`.

## Prepare native dependencies

On Linux or macOS:

```bash
bash tools/fetch-engines.sh
```

On Windows PowerShell:

```powershell
powershell -ExecutionPolicy Bypass -File tools\fetch-engines.ps1
```

Both scripts download the pinned `llama.cpp` (`v1.0.0`) and `whisper.cpp` (`v1.9.5`) archives from GitHub, verify their SHA-256 hashes and unpack them into `third_party/` (excluded from Git).

The native libraries target `arm64-v8a` (CPU-only, ARMv8.2 dot-product and FP16). Each engine links its own `ggml` statically with hidden symbols, and speech vs. text/vision engines are never kept in RAM at the same time.

## Build and test

```bash
# Linux / macOS
./gradlew testDebugUnitTest assembleDebug
```

```powershell
# Windows PowerShell
.\gradlew.bat testDebugUnitTest assembleDebug
```

Debug APKs are written under `build/outputs/apk/debug/MindMylo-debug.apk`. Configure your Android SDK via `ANDROID_HOME` or an untracked `local.properties`.

## Sign your own release

Create an Android signing key, keep a private backup, and configure an untracked `keystore.properties` beside `build.gradle.kts` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`), then run:

```bash
./gradlew assembleRelease
```

Never commit keys, `keystore.properties` or machine-local paths.

## Project layout

- `src/main/java/com/craft/capturespace/`: application entry, Material 3 Compose UI, SQLite storage, `.zip` backup/restore, capture/import and multilingual AI pipeline.
- `src/main/cpp/`: `llama.cpp` / `libmtmd` JNI bridge.
- `whisper/`: `whisper.cpp` JNI bridge and Android library module.
- `src/main/res/values*/`: localized strings (`en`, `pl`, `de`, `es`, `fr`, `uk`).
- `src/test/`: JVM unit tests.
- `tools/fetch-engines.sh` & `tools/fetch-engines.ps1`: pinned C++ engine fetchers.
- `.github/workflows/build-apk.yml`: automated CI build and GitHub Releases APK publisher on `main`.
- `LICENSE`, `NOTICES` and `src/main/assets/NOTICES.txt`: MindMylo source-available license, upstream MIT attribution and third-party licences.
