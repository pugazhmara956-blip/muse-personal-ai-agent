# MUSE — Personal Autonomous AI Agent

**MUSE** is a real, working, cross-device personal AI assistant powered by the **official Google Gemini API** (`google-genai` Interactions API). It unites your **Android smartphone**, **Windows 11 laptop**, **Google Chrome browser**, and **live web search** around one shared AI brain and synchronized personal memory — with full **English and Tamil (தமிழ்)** support.

![Platform](https://img.shields.io/badge/Android-Kotlin%20%2B%20Compose-4f8cff)
![Backend](https://img.shields.io/badge/Backend-FastAPI%20%2B%20Gemini-8b5cf6)
![Windows](https://img.shields.io/badge/Windows%2011-Python%20Agent-22d3ee)
![Chrome](https://img.shields.io/badge/Chrome-Manifest%20V3-22c55e)

## Project Modules

| Module | Directory | Description |
|---|---|---|
| **A. Android App** | [`app/`](app/) | Native Kotlin + Jetpack Compose Material 3 app with animated AI orb, voice EN/TA, persistent chat, SAF attachments, QR/code pairing, Accessibility Service, Notification Listener |
| **B. Windows 11 Agent** | [`windows_agent/`](windows_agent/) | Safe Python agent for launching/closing apps, files, documents (`.md`/`.docx`), Python execution, approved commands, screenshots, and local Chrome bridge |
| **C. Chrome Extension** | [`chrome_extension/`](chrome_extension/) | Manifest V3 extension inspecting/controlling open tabs, Amazon/Gmail/YouTube/Canva workflows, side panel, toast feedback, and CAPTCHA/OTP/payment guards |
| **D–G. Shared Backend** | [`backend/`](backend/) | FastAPI server, Google Gemini Interactions API brain (`gemini-helium`), SQLite memory & chat DB, web search, QR pairing, SHA-256 hashed device tokens, WebSocket hub, built-in web dashboard |
| **CI / APK Build** | [`.github/workflows/`](.github/workflows/) | Automated APK build (`MUSE-Android-APK`) + backend/agent/extension tests |

## Key Features

- **Google Gemini AI Brain** (`google-genai` >= 3.8.0): General Q&A, coding, math, science, creative writing, business, Tamil & English, image/document input, multi-step tool calling, and error recovery.
- **Live Web Search**: Supports Tavily, Serper, or zero-key DuckDuckGo fallback for current prices, news, and facts.
- **Voice Assistant**: English & Tamil STT/TTS, configurable speed, barge-in interruption, continuous conversation, privacy mute, and Android-compliant foreground microphone service.
- **Universal Chrome Automation**: Lists/switches tabs, inspects interactive elements, clicks, fills forms, scrolls, reads page text, downloads files, and pauses safely at CAPTCHA/OTP/payment gates.
- **Windows 11 Control**: Workspace-guarded file operations, safe app launching/closing, document creation, Python runner, screenshot capture, and command safety classification.
- **Persistent Personal Memory**: View, add, edit, and delete synced memories; automatically blocks passwords, API keys, OTPs, and card numbers.
- **Secure Device Pairing**: 8-character codes + QR PNG payloads exchanged for high-entropy Bearer tokens stored as SHA-256 hashes. Revoke devices anytime.

## Quick Start

1. Copy `.env.example` → `.env` and set `GEMINI_API_KEY` (never commit `.env`!).
2. Start backend: `pip install -r backend/requirements.txt && python backend/start_backend.py`.
3. Open `http://127.0.0.1:8000` for the web dashboard and QR pairing.
4. Full step-by-step instructions: **[docs/SETUP_AND_PAIRING.md](docs/SETUP_AND_PAIRING.md)**.
5. Architecture & security model: **[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)**.
6. Android always-listening & privacy disclosures: **[docs/ANDROID_PRIVACY_AND_LIMITS.md](docs/ANDROID_PRIVACY_AND_LIMITS.md)**.

## Automated Android APK Build

GitHub Actions (`.github/workflows/build-apk.yml`) runs unit tests and builds:

- Debug APK path: `app/build/outputs/apk/debug/app-debug.apk`
- Artifact name: **`MUSE-Android-APK`**
- Optional signed Release APK when `ANDROID_KEYSTORE_*` repository secrets are configured.

## Running Tests Locally

```bash
# Backend tests
pytest backend/tests -v

# Windows agent tests
pytest windows_agent/tests -v

# Chrome extension validation
node chrome_extension/tests/validate_extension.mjs

# Android unit tests & debug APK
gradle testDebugUnitTest assembleDebug
```

## License

MIT License — see [LICENSE](LICENSE).
