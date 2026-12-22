<div align="center">

<img src="assets/icon-512.png" width="128" alt="MindMylo logo" />

# MindMylo

**Private, 100% offline AI voice notes, meeting recorder & tasks for Android.**

[![Latest Release](https://img.shields.io/badge/Latest%20Release-v1.5.0-0B57D0?style=for-the-badge&logo=github&logoColor=white)](https://github.com/Filmowca/MindMyLo/releases/tag/mindmylo-latest)
[![Android 8.0+ (arm64-v8a)](https://img.shields.io/badge/Android-8.0%2B%20%C2%B7%20arm64--v8a-2E7D32?style=for-the-badge&logo=android&logoColor=white)](https://github.com/Filmowca/MindMyLo/releases/tag/mindmylo-latest)
[![Kotlin · Jetpack Compose · Material You](https://img.shields.io/badge/Kotlin-Jetpack%20Compose%20%C2%B7%20Material%20You-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](#key-features)
[![100% Offline AI: Whisper + Qwen3.5](https://img.shields.io/badge/100%25%20Offline%20AI-Whisper%20%2B%20Qwen3.5-E65100?style=for-the-badge)](#ai-models)
[![License: Source-Available (All Rights Reserved)](https://img.shields.io/badge/License-Source--Available%20%28All%20Rights%20Reserved%29-546E7A?style=for-the-badge)](LICENSE)

<p>
  <a href="https://github.com/Filmowca/MindMyLo/releases/tag/mindmylo-latest"><b>Download APK</b></a>
  &nbsp;•&nbsp;
  <a href="#key-features"><b>Features</b></a>
  &nbsp;•&nbsp;
  <a href="#ai-models"><b>AI Models</b></a>
  &nbsp;•&nbsp;
  <a href="#privacy"><b>Privacy</b></a>
  &nbsp;•&nbsp;
  <a href="#buy-me-a-coffee"><b>Buy me a coffee</b></a>
</p>

</div>

---

## Why MindMylo?

MindMylo is a free, ad-free, private space for voice notes, meetings, screenshots, photos, documents and links — powered entirely by on-device AI.

- **Zero cloud sync, zero account, zero API keys** — no sign-up, no subscription and no server-side processing.
- **100% offline AI** — Whisper transcribes speech and Qwen3.5 understands text, images and documents locally on your phone's CPU. Once a model profile is downloaded, no internet connection is needed.
- **No ads, no trackers, no analytics** — 100% free for personal use, with the source code published for transparency.
- **Local-only storage** — captures stay in private app storage and automatic Android cloud backup is disabled; you control backups and exports.
- **Built for everyday capture** — a quick voice note, a long meeting, a scanned PDF or a shared link all land in one organised, searchable library.

---

## Key Features

- **On-device AI pipeline** — Whisper speech-to-text and Qwen3.5 text & vision inference via `whisper.cpp`, `llama.cpp` and `libmtmd` produce a concise title, 3–4 bullet summary, key details, automatic tags, tasks/reminders and events — fully offline.
- **Meeting mode** — long background recordings with pause/resume; chunked Map-Reduce summarisation turns them into structured Meeting Minutes with main topics, decisions and action items, with live progress.
- **Voice notes with key moments** — mark important moments while recording using the flag button or a single volume-down press; play back audio, read the transcript and switch between summary and transcript.
- **Capture from anywhere** — swipe-in edge panel with a radial pie menu (up to 4 reorderable actions: voice, screen, note, camera), Quick Settings tile, volume-down double-press/hold shortcuts, floating button, notification shortcut, home-screen shortcut, digital assistant trigger and system Share sheet.
- **Photos, documents & links** — capture or share screenshots and photos; import PDF, DOCX, XLSX, PPTX, TXT, Markdown, CSV, HTML and JSON files (scanned PDFs go through the vision path); and optionally fetch consent-based public previews for shared links while private pages are skipped.
- **Tasks, reminders & calendar** — AI-extracted tasks and events plus manual ones, one-tap check-off, deadline notifications with configurable lead time, "Add to calendar" actions and an optional prompt to add detected tasks to your calendar.
- **Smart organisation & search** — automatic `#tags` with tag filtering, thematic collections with related-note suggestions, keyword search across notes/recordings/tasks, on-device AI answers with sources for questions, and a 30-day Trash.
- **Material You design** — Jetpack Compose Material 3 with Android 12+ dynamic wallpaper colors, light/dark/system themes, monochrome launcher icon, edge-to-edge layout and a home-screen widget showing the 3 latest incomplete tasks with one-tap check-off plus quick voice recording.
- **6 languages** — full interface, speech transcription and AI output in English, Polski, Deutsch, Español, Français and Українська, with per-app language switching and speech auto-detect or match-app options.
- **Backup, export & sharing** — lightweight `.zip` backup and restore via Android's Storage Access Framework (Google Drive, cloud or local storage) with manifest/schema verification, excluding heavy AI models; quarterly 90-day backup reminder; save notes as Markdown, PDF, image or audio; copy or share a clean summary.
- **Update checks** — manual "Check for updates" or automatic checks every 7 days against GitHub Releases, with an in-app banner when a newer APK is available.

---

## Screenshots

Fresh **Material You** screenshots of the current MindMylo interface are coming soon.

<!--
  AUTHOR NOTE — how to add the new Material You screenshots:
  1. Save 3–4 tall PNG screenshots (portrait, same device/theme) into assets/screenshots/,
     for example: home.png, capture.png, recording.png, transcript.png.
  2. Uncomment the gallery below and adjust the file names and captions if needed.
  3. Keep the fixed width="220" and no border styling for a clean horizontal gallery.

<table>
  <tr>
    <td align="center" width="25%"><img src="assets/screenshots/home.png" width="220" alt="MindMylo — Material You notes feed"><br><sub><b>Notes</b></sub></td>
    <td align="center" width="25%"><img src="assets/screenshots/capture.png" width="220" alt="MindMylo — Material You quick capture"><br><sub><b>Quick capture</b></sub></td>
    <td align="center" width="25%"><img src="assets/screenshots/recording.png" width="220" alt="MindMylo — Material You meeting and voice recording"><br><sub><b>Meeting &amp; recording</b></sub></td>
    <td align="center" width="25%"><img src="assets/screenshots/transcript.png" width="220" alt="MindMylo — Material You AI summary and tasks"><br><sub><b>AI summary &amp; tasks</b></sub></td>
  </tr>
</table>
-->

---

## AI Models

MindMylo detects your phone's physical RAM and recommends the right **Hardware-Aware Profile**. Each profile bundles a speech model, a multimodal LLM and a paired vision projector (`mmproj`). Models are never bundled in the APK — they are downloaded on demand from Hugging Face (Wi-Fi only by default, resumable, verified by exact byte size and SHA-256) or imported from storage. Unused profiles can be removed in one tap.

| Profile | Target RAM | Speech Model | Multimodal LLM + Vision | Download Size |
| :--- | :---: | :--- | :--- | ---: |
| **Light / Fast** *(default)* | **6+ GB** | `ggml-small-q5_1.bin` · Whisper Small | `Qwen3.5-0.8B-Q4_K_M.gguf` + `mmproj-F16.gguf` | **~928 MB** |
| **Balanced** | **8+ GB** | `ggml-large-v3-turbo-q5_0.bin` · Whisper Large v3 Turbo | `Qwen3.5-2B-Q4_K_M.gguf` + `mmproj-Qwen3.5-2B-F16.gguf` | **~2.52 GB** |
| **Flagship / Max** | **12+ GB** | `ggml-large-v3-turbo-q5_0.bin` · Whisper Large v3 Turbo | `Qwen3.5-4B-Q4_K_M.gguf` + `mmproj-Qwen3.5-4B-F16.gguf` | **~3.99 GB** |

> [!NOTE]
> On-device inference requires `arm64-v8a` with ARMv8.2 dot-product and FP16 instructions. After downloading a profile, tap **Check active AI engine** in Settings to run a real text + image self-test and report timings and RAM usage.

---

## Quick Start

<p align="center">
  <a href="https://github.com/Filmowca/MindMyLo/releases/latest/download/MindMylo.apk">
    <img src="https://img.shields.io/badge/Download%20MindMylo.apk-Latest%20Release-238636?style=for-the-badge&logo=android&logoColor=white" alt="Download MindMylo.apk">
  </a>
  <a href="https://github.com/Filmowca/MindMyLo/releases/tag/mindmylo-latest">
    <img src="https://img.shields.io/badge/GitHub%20Releases-mindmylo--latest-0B57D0?style=for-the-badge&logo=github&logoColor=white" alt="MindMylo GitHub Releases">
  </a>
</p>

1. **Download & install** — grab **`MindMylo.apk`** from [Releases](https://github.com/Filmowca/MindMyLo/releases/tag/mindmylo-latest) and install it on your Android 8.0+ phone (allow installs from unknown sources if prompted). No account or API key is needed.
2. **Set up local AI** — open **Settings → Manage AI models & profiles**, choose the profile recommended for your phone's RAM and tap **Download profile models**. Then tap **Check active AI engine** to verify text and vision inference on your device.
3. **Capture offline** — tap **Record**, start a **Meeting**, use the edge panel or a shortcut, or share a photo, document or link into MindMylo. Transcription, summaries, tags and tasks are generated locally on your phone.

**Requirements:** Android 8.0+ (API 26+), `arm64-v8a` with ARMv8.2 dot-product and FP16 for on-device AI, Android 11+ for direct whole-screen capture, and Android 12+ for Material You dynamic colors. See [Installation & device setup](docs/INSTALL.md).

---

## Privacy

> [!IMPORTANT]
> **MindMylo stores everything locally on your phone.** Notes, recordings, transcripts, summaries, tags, tasks, settings and AI models stay in private app storage — there is no cloud sync and automatic Android cloud backup is disabled. Export a `.zip` backup regularly (for example to Google Drive) from **Settings → Backup & data transfer** so you don't lose data when switching phones or uninstalling MindMylo.

MindMylo needs no account and no API key. Network access is limited to model downloads from Hugging Face, optional consent-based public link previews (private or login-gated pages are skipped), GitHub Releases update checks (automatic weekly checks can be disabled in Settings), and sharing, backups or links you initiate. Read [docs/PRIVACY.md](docs/PRIVACY.md) for details.

---

<details>
<summary><b>Build from Source (Developers)</b></summary>

<br>

**Toolchain:** JDK 17 · Android SDK 35 · NDK `28.2.13676358` · CMake `3.22.1`

**Linux / macOS**

```bash
bash tools/fetch-engines.sh
./gradlew testDebugUnitTest assembleDebug
```

**Windows (PowerShell)**

```powershell
powershell -ExecutionPolicy Bypass -File tools\fetch-engines.ps1
.\gradlew.bat testDebugUnitTest assembleDebug
```

The debug APK is written to `build/outputs/apk/debug/MindMylo-debug.apk`. Native engines are fetched from pinned, SHA-256-verified sources. See [Build guide](docs/BUILDING.md) for project layout and release signing.

</details>

---

## Buy me a coffee

MindMylo is **100% free and ad-free**. If it saves you time, voluntary support keeps development going.

<p align="center">
  <a href="https://suppi.pl/filmowca"><img src="https://img.shields.io/badge/Poland-Suppi.pl-0B57D0?style=for-the-badge" alt="Buy me a coffee — Poland (Suppi.pl)"></a>
  <a href="https://ko-fi.com/filmowca"><img src="https://img.shields.io/badge/Global-Ko--fi-FF5E5B?style=for-the-badge&amp;logo=kofi&amp;logoColor=white" alt="Buy me a coffee — Global (Ko-fi)"></a>
</p>

---

## License

**MindMylo is Source-Available — All Rights Reserved and 100% free for personal use.**

- **Allowed:** download, install and use official builds on your own device for private, non-commercial personal use; view and inspect the source code for transparency, security review or educational reference; build a copy strictly for personal use on your own device.
- **Not allowed without prior written permission:** copying, rebranding, modifying for distribution, creating derivative apps, redistributing (free or commercial), or publishing MindMylo on app stores, APK mirrors or any other distribution channel.
- **Upstream notice:** foundational code from the original [Open Essential](https://github.com/X0D4N/Open-Essential) project by **Fahad Abdulla ([X0D4N](https://github.com/X0D4N))** remains under its original MIT License, reproduced in full in [LICENSE](LICENSE).

See [LICENSE](LICENSE) for complete terms. Copyright © 2026 Filmowca.

---

## Credits & Acknowledgements

- **[Open Essential](https://github.com/X0D4N/Open-Essential)** by **Fahad Abdulla ([X0D4N](https://github.com/X0D4N))** — original project and foundational local-first Android capture architecture, MIT License.
- **Qwen** (Alibaba Cloud) — Qwen3.5-0.8B / 2B / 4B models, Apache-2.0.
- **Unsloth** — GGUF conversion, quantization and paired `mmproj` vision projectors, Apache-2.0.
- **OpenAI Whisper** — Whisper Small and Whisper Large v3 Turbo speech models, MIT.
- **ggml** — `llama.cpp`, `libmtmd` and `whisper.cpp` native inference engines, MIT.
- **AndroidX / Jetpack Compose** and **PDFBox-Android** — UI and document parsing libraries, Apache-2.0.

Full third-party notices: [NOTICES](NOTICES) · [Model & engine credits](docs/CREDITS.md) (also bundled inside the app).
