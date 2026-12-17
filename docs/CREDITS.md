# Model, engine and upstream credits

MindMylo's application code is source-available under **All Rights Reserved (100% free for personal use)** — see [`LICENSE`](../LICENSE). Third-party components and upstream code keep their own licences — see the full notices in [`NOTICES`](../NOTICES) (bundled inside the app at `src/main/assets/NOTICES.txt`).

## Upstream project

- **[Open Essential](https://github.com/X0D4N/Open-Essential)** by **[X0D4N](https://github.com/X0D4N)** (Fahad Abdulla) — MIT License. MindMylo builds upon Open Essential's local-first Android capture architecture and native JNI engine integration.

## On-device AI models

| Component | Credit | Source | Licence |
| --- | --- | --- | --- |
| Qwen3.5-0.8B / 2B / 4B | Qwen team, Alibaba Cloud | https://huggingface.co/Qwen | Apache-2.0 |
| Q4_K_M GGUF & paired `mmproj` vision projectors | Unsloth conversion & quantization | https://huggingface.co/unsloth | Apache-2.0 |
| Whisper Small & Whisper Large v3 Turbo | OpenAI | https://github.com/openai/whisper | MIT |
| ggml Whisper conversions | whisper.cpp contributors | https://huggingface.co/ggerganov/whisper.cpp | MIT |

Model weights are downloaded on demand by the user or imported from device storage; they are neither bundled inside the APK nor committed to the repository.

## Native engines and libraries

- **llama.cpp / libmtmd and ggml** (`v1.0.0`): https://github.com/ggml-org/llama.cpp (MIT)
- **whisper.cpp and ggml** (`v1.9.5`): https://github.com/ggml-org/whisper.cpp (MIT)
- **AndroidX, Material Design 3 & Jetpack Compose**: https://developer.android.com/jetpack (Apache-2.0)
- **PDFBox-Android**: https://github.com/TomRoush/PdfBox-Android, based on Apache PDFBox (Apache-2.0)

Archive SHA-256 hashes for the native engines are enforced by `tools/fetch-engines.sh` and `tools/fetch-engines.ps1`.

Names are used strictly for attribution, not endorsement. MindMylo is an independent source-available project (100% free for personal use) and is not affiliated with Nothing Technology, Google, Alibaba Cloud (Qwen), Unsloth, OpenAI or the ggml authors.
