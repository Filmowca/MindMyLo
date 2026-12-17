# Privacy

MindMylo processes voice recordings, notes, images and documents locally using on-device AI models. It requires no user account and no AI API key.

## Local storage and offline analysis

Captures, voice recordings, notes, transcripts, AI summaries, tasks, collections and search indexes are stored in the app's private storage on your phone. AI model weights are downloaded or imported into private app storage and executed locally on the device CPU via `llama.cpp` / `libmtmd` and `whisper.cpp`.

Automatic Android cloud backup is disabled in the manifest so your captures are never uploaded silently in the background. When you want to back up or move your library to another phone, you can explicitly export an encrypted-transport or user-chosen `.zip` backup via Android's Storage Access Framework (for example to Google Drive or local storage). Deleted notes stay in Trash for 30 days unless permanently removed earlier.

## Network activity

- **Model downloads:** only when you tap Download in the AI models screen, MindMylo downloads the selected model files from Hugging Face and verifies their byte size and SHA-256 hash.
- **Public link previews (optional):** on your first shared URL, MindMylo asks whether it may fetch public Open Graph / oEmbed metadata (title, description, thumbnail). You can toggle this anytime in Settings. Only the shared URL is requested; your notes never leave the phone, and private/login-only pages are skipped.
- **User-initiated sharing, backup and support links:** exporting a note or `.zip` backup, or opening an external link (such as voluntary support pages in Settings), happens solely when you tap the corresponding action.

## Optional permissions

- **Microphone:** required only when recording voice notes (with a visible foreground notification).
- **Accessibility service (optional):** used solely to detect volume-down shortcuts, show the optional floating capture button, record the foreground app name as screenshot context, and take a screenshot when triggered by you. It never reads typed text or screen contents in the background.
- **Notifications & exact alarms (optional):** used for recording/download progress, quick-capture notification shortcut and task/event reminders.
- **Media location (optional):** preserves EXIF GPS coordinates on photos you explicitly share into MindMylo.
