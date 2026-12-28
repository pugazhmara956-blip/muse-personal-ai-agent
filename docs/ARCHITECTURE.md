# MUSE Architecture

MUSE connects four components around one shared Google Gemini AI brain and persistent memory database.

```mermaid
flowchart LR
    Phone["Android App (Kotlin + Compose)"] <-->|"REST + WebSocket (Bearer Token)"| Backend["FastAPI Backend + DeviceHub"]
    Laptop["Windows 11 Agent (Python)"] <-->|"WebSocket (Bearer Token)"| Backend
    Chrome["Chrome MV3 Extension"] <-->|"Local WebSocket (127.0.0.1:8765)"| Laptop
    Backend <-->|"google-genai Interactions API"| Gemini["Google Gemini (gemini-helium)"]
    Backend <--> DB[("SQLite: Memory, Chats, Devices, Tasks")]
    Backend <--> Search["Web Search (Tavily / Serper / DuckDuckGo)"]
```

## Security Design

- **Zero hardcoded API keys**: `GEMINI_API_KEY` stays strictly on the backend in environment variables / `.env`. It is never bundled in the Android APK, Chrome extension, or GitHub repo.
- **Hashed device tokens**: Pairing issues a CSPRNG bearer token (`muse_...`). Only its SHA-256 hash is stored in SQLite. Devices can be revoked anytime.
- **Sensitive memory blocker**: Passwords, API keys, OTPs, tokens, and card-like numbers are automatically rejected before writing to personal memory.
- **Human-in-the-loop approvals**: Destructive Windows commands, file deletions, purchases, payments, and sending emails/messages pause for explicit user approval.
- **Browser safety**: The Chrome extension detects CAPTCHA, OTP, and 2FA screens and never attempts to bypass them or fill password fields.
