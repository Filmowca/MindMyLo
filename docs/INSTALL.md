# Installation and device setup

## Install the app

Download `MindMylo.apk` from the repository's Releases page and open it on your Android phone. If prompted, allow your file manager or browser to install apps from that source. No account or AI API key is needed.

App identity: `com.filmowca.mindmylo`. Version **1.5.0** (version code **7**). Updates must share the same package ID and signing key to install over an existing copy while keeping its data.

## Device requirements

- Android **8.0 / API 26** or later for installation.
- On-device AI: **arm64-v8a**, with ARMv8.2 dot-product and FP16 instructions. MindMylo checks CPU capabilities before loading its native engines.
- Whole-screen capture: Android **11 / API 30** or later, with the optional accessibility shortcut enabled.
- Android **12 / API 31** or later for dynamic Material You wallpaper colors (with Google Material 3 palette fallback on earlier versions).
- Supported UI, speech transcription and AI output languages: **English**, **Polski**, **Deutsch**, **Español**, **Français** and **Українська**.

## Set up local AI profiles

Open **Settings → Manage AI models & profiles**. MindMylo detects your phone's physical RAM and highlights the recommended profile:

| Profile | Target RAM | Files | Total Size |
| --- | --- | --- | --- |
| **Light / Fast** *(default)* | 6+ GB RAM | `Qwen3.5-0.8B-Q4_K_M.gguf`, `mmproj-F16.gguf`, `ggml-small-q5_1.bin` | ~928 MB |
| **Balanced** | 8+ GB RAM | `Qwen3.5-2B-Q4_K_M.gguf`, `mmproj-Qwen3.5-2B-F16.gguf`, `ggml-large-v3-turbo-q5_0.bin` | ~2.52 GB |
| **Flagship / Max** | 12+ GB RAM | `Qwen3.5-4B-Q4_K_M.gguf`, `mmproj-Qwen3.5-4B-F16.gguf`, `ggml-large-v3-turbo-q5_0.bin` | ~3.99 GB |

Each download or manual file import is verified by exact byte count and SHA-256 checksum. Each Qwen3.5 variant stores its own paired vision projector (`mmproj`) so switching profiles never mixes incompatible weights. Unused models from other profiles can be deleted with one tap to free storage.

Run **Check active AI engine** after downloading. AI summaries, dates and suggested tasks are generated locally; verify important details against the original capture.

## Backup & data transfer (.zip)

Open **Settings → Backup & data transfer**:

- **Export full backup (.zip)** saves your SQLite database (`space.db`), audio recordings, photos, attachments and preferences to **Google Drive**, a cloud provider or local phone storage via Android's Storage Access Framework. Heavy AI model files are excluded so backups stay compact.
- **Restore backup (.zip)** verifies the backup manifest and SQLite schema before atomically restoring your library and rescheduling reminders.

## Capture shortcuts

You can capture via the in-app Record button, system Share sheet, Quick Settings tile (`MindMylo capture`), persistent notification shortcut or floating button.

For volume-key shortcuts, open **Settings → Capture shortcuts** and enable **MindMylo button shortcuts** in Android Accessibility settings. On Android 13+, sideloaded APKs may show **Restricted setting** on first attempt: open **App info → ⋮ → Allow restricted settings**, confirm, then enable the service in Accessibility.

For power-button capture, select **MindMylo** as Android's default digital assistant where supported by your device.

## Documents and links

Supported document parsers: PDF, DOCX, XLSX, PPTX, TXT, Markdown, CSV, HTML and JSON. Convert legacy binary DOC/XLS/PPT files to modern formats before importing.

Public link previews are optional and consent-controlled; private or login-gated pages are skipped. See [Privacy](PRIVACY.md) for details.
