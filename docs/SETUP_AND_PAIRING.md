# MUSE Setup & Pairing Guide (Beginner Friendly)

## 1. Configure Environment Variables

Copy `.env.example` to `.env` in the repo root and add your Gemini API key:

```bash
cp .env.example .env
```

Edit `.env`:
```env
GEMINI_API_KEY=your_real_key_from_aistudio.google.com
GEMINI_MODEL=gemini-helium
MUSE_PUBLIC_URL=http://<YOUR_LAPTOP_LAN_IP>:8000
```

> Never commit `.env` to GitHub. `.gitignore` already excludes it.

## 2. Start the MUSE Backend

```bash
python -m venv .venv
# Windows PowerShell:
.venv\Scripts\Activate.ps1
# Linux / macOS:
source .venv/bin/activate

pip install -r backend/requirements.txt
python backend/start_backend.py
```

Open `http://127.0.0.1:8000` in Chrome to see the MUSE Web Dashboard.

## 3. Pair & Start the Windows 11 Agent

1. In the MUSE Web Dashboard, click **Devices & Pairing → Generate Pairing QR**.
2. Copy the 8-character code (e.g. `ABCD-1234`).
3. Install dependencies and pair:
   ```powershell
   pip install -r windows_agent/requirements.txt
   python windows_agent/pair_cli.py --backend http://127.0.0.1:8000 --code ABCD-1234
   ```
4. Paste the printed `MUSE_DEVICE_TOKEN=...` line into your `.env` file.
5. Start the Windows agent:
   ```powershell
   python windows_agent/run_agent.py
   ```

## 4. Install the Chrome Browser Extension

1. Open Google Chrome and visit `chrome://extensions`.
2. Turn on **Developer mode** (top right).
3. Click **Load unpacked**.
4. Select the `chrome_extension` folder inside this repository.
5. Pin **MUSE — Browser Agent** to your toolbar and click **Open Full Side Panel**.
   It automatically connects to the Windows agent bridge at `ws://127.0.0.1:8765`.

## 5. Install & Pair the Android App

1. Download `MUSE-Android-APK` from your GitHub Actions run artifact.
2. Unzip it and install `app-debug.apk` on your Android phone (allow "Install unknown apps" for your file manager/browser).
3. Open **MUSE** on Android and allow Microphone & Notification permissions.
4. Go to **Settings**, set **Backend URL** to `http://<YOUR_LAPTOP_LAN_IP>:8000` (or your HTTPS tunnel URL for remote access), and tap **Save & Reconnect**.
5. Generate a fresh pairing code from the dashboard (or run `python windows_agent/pair_cli.py --create-phone-qr`).
6. Open the **Devices** tab in the Android app, paste the pairing code or QR JSON, and tap **Connect & Pair Device**.

### Independent Android Usage
As long as your MUSE backend is hosted on a reachable server (or running on your PC), Android AI conversations, voice chat, and memory work independently — your Windows laptop agent does **not** need to be running for ordinary Q&A, coding help, Tamil/English chat, or web search.
