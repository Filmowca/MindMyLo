# MindMylo

<p>
  <img src="assets/badges/version.svg" alt="version: 1.5.0">
  <img src="assets/badges/android.svg" alt="install: Android 8.0+">
  <img src="assets/badges/ui.svg" alt="UI: Kotlin / Compose">
  <a href="LICENSE"><img src="assets/badges/license.svg" alt="license: Source-Available (All Rights Reserved)"></a>
</p>

**MindMylo** is a **100% free, ad-free, source-available** personal notes, voice recorder and capture space for Android powered entirely by **local, offline on-device AI**. Record voice notes, save screenshots, photos, PDFs, Office documents and web links — MindMylo transcribes speech, extracts concise 3–4 bullet-point summaries and actionable tasks/reminders directly on your phone's processor, with **no cloud account and no API key**.

**Kotlin 2.1 · Jetpack Compose Material Design 3 (Material You) · On-device Whisper & Qwen3.5 · All Rights Reserved (100% free for personal use)**

---

## Key Features

- **100% Free, Ad-Free & Offline On-Device AI:** Speech recognition (`whisper.cpp`) and multimodal text + vision understanding (`llama.cpp` / `libmtmd` + `Qwen3.5`) run locally on your Android device. Your recordings and notes never leave your phone.
- **Google Material Design 3 & Material You:** Clean, modern interface with Android 12+ dynamic wallpaper colors (`dynamicLightColorScheme` / `dynamicDarkColorScheme`), themed monochrome launcher icon support, chronological notes feed and one-tap checkable task lists.
- **Full Multilingual Experience (6 Languages):** Instant per-app UI switching, Whisper speech transcription and dynamic AI summaries/tasks in **English**, **Polski**, **Deutsch**, **Español**, **Français** and **Українська**.
- **3 Hardware-Aware AI Model Profiles:** Automatic device RAM detection recommends the best profile for your phone, with SHA-256 & byte-size verification, paired vision projectors (`mmproj`) and one-tap cleanup of unused models:
  | Profile | Target RAM | Speech Model | Multimodal LLM + Vision | Download Size |
  | --- | --- | --- | --- | --- |
  | **Light / Fast** *(default)* | **6+ GB RAM** | `ggml-small-q5_1.bin` | `Qwen3.5-0.8B-Q4_K_M.gguf` + `mmproj` | ~928 MB |
  | **Balanced** | **8+ GB RAM** | `ggml-large-v3-turbo-q5_0.bin` | `Qwen3.5-2B-Q4_K_M.gguf` + `mmproj` | ~2.52 GB |
  | **Flagship / Max** | **12+ GB RAM** | `ggml-large-v3-turbo-q5_0.bin` | `Qwen3.5-4B-Q4_K_M.gguf` + `mmproj` | ~3.99 GB |
- **Lightweight `.zip` Backup & Google Drive Transfer:** Export and restore your entire database of notes, tasks, voice recordings, attachments and settings as a compact `.zip` archive (excluding heavy AI model files) directly to **Google Drive**, cloud providers or local storage via Android's Storage Access Framework.
- **Capture Without Extra Hardware:** Record or capture from anywhere using the Quick Settings tile, volume-down shortcuts (double-press for screenshot, hold for voice), Android digital assistant shortcut, floating button or system Share sheet.

---

## Quick Start

1. Download **`MindMylo.apk`** from the [**Releases**](https://github.com/Filmowca/MindMyLo/releases) page of [https://github.com/Filmowca/MindMyLo](https://github.com/Filmowca/MindMyLo) and install it on your Android 8.0+ phone.
2. Open **Settings → Manage AI models & profiles**, pick the profile recommended for your phone's RAM, and tap **Download profile models** (Wi-Fi only by default, resumable, SHA-256 verified).
3. Tap **Check active AI engine** to verify text and vision inference on your device, then start recording or capturing notes offline.

> **Requirements:** Android 8.0+ (`arm64-v8a` with ARMv8.2 dot-product and FP16 instructions for on-device AI; Android 11+ for direct whole-screen capture). See [Installation and device setup](docs/INSTALL.md) and [Privacy](docs/PRIVACY.md) for details.

---

## Build from Source

Requires **JDK 17**, **Android SDK 35**, **NDK 28.2.13676358** and **CMake 3.22.1**.

```bash
# Linux / macOS: fetch and SHA-256 verify pinned llama.cpp & whisper.cpp sources
bash tools/fetch-engines.sh

# Run unit tests and build MindMylo-debug.apk
./gradlew testDebugUnitTest assembleDebug
```

On Windows PowerShell, run `powershell -ExecutionPolicy Bypass -File tools\fetch-engines.ps1` followed by `.\gradlew.bat assembleDebug`. See [Build guide](docs/BUILDING.md) for project layout and release signing.

---

## Support

> **MindMylo is 100% free for personal use, source-available and ad-free.**
> If MindMylo saves you time and you would like to support ongoing development and maintenance, voluntary contributions are warmly appreciated:

<p align="center">
  <a href="https://suppi.pl/filmowca"><img src="assets/badges/suppi-pl.svg" alt="Support on Suppi.pl (Poland / BLIK & PLN)" height="44"></a>
  &nbsp;&nbsp;
  <a href="https://ko-fi.com/filmowca"><img src="assets/badges/kofi-global.svg" alt="Support on Ko-fi (Global / Card & PayPal)" height="44"></a>
</p>

- **Poland (PL — BLIK / szybkie przelewy):** [https://suppi.pl/filmowca](https://suppi.pl/filmowca)
- **Global (Card / PayPal):** [https://ko-fi.com/filmowca](https://ko-fi.com/filmowca)

---

## License

**MindMylo** is **source-available** software distributed under **All Rights Reserved (100% free for personal use)** — Copyright (c) 2026 Filmowca.

- **Free personal use & code transparency:** You may freely download, install and use MindMylo for private personal use, as well as view and inspect the source code in [https://github.com/Filmowca/MindMyLo](https://github.com/Filmowca/MindMyLo).
- **Restrictions:** Copying, rebranding, redistribution (free or commercial) and publishing in app stores or third-party platforms without prior written permission of the author are strictly prohibited.
- **Upstream MIT notice:** Foundational code from the original [**Open Essential**](https://github.com/X0D4N/Open-Essential) project by **Fahad Abdulla ([X0D4N](https://github.com/X0D4N))** retains its original MIT License attribution included in full inside [LICENSE](LICENSE).

See [LICENSE](LICENSE) for complete terms.

---

## Credits & Acknowledgements

- **Upstream foundation:** MindMylo is based on the [**Open Essential**](https://github.com/X0D4N/Open-Essential) project created by **[X0D4N](https://github.com/X0D4N)** (Fahad Abdulla), originally published under the MIT License (preserved in [LICENSE](LICENSE)). Thank you for building a clean, privacy-respecting local-AI architecture for Android.
- **AI models & engines:** **Qwen team** (Qwen3.5-0.8B / 2B / 4B, Apache 2.0), **Unsloth** (GGUF conversion & quantization), **OpenAI** (Whisper Small & Large v3 Turbo, MIT), and **ggml contributors** (`llama.cpp`, `libmtmd`, `whisper.cpp`, MIT).
- **Libraries:** **AndroidX / Jetpack Compose** and **PDFBox-Android** (Apache 2.0).

MindMylo is distributed under **All Rights Reserved (100% free for personal use, source-available)** — see [LICENSE](LICENSE). Full third-party notices and model licences are available in [NOTICES](NOTICES) and [Model and engine credits](docs/CREDITS.md).
