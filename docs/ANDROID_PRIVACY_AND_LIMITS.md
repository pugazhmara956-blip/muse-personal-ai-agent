# Android Privacy, Permissions & Always-Listening Limits

## Why "Hey MUSE" Uses a Foreground Service

Android strictly forbids silent background microphone recording by third-party apps (since Android 9+ and tightened further in Android 12–15). True screen-off, ultra-low-power hardware hotword detection ("Hey Google") requires privileged system/OEM DSP access unavailable to normal APKs.

MUSE implements **Android-compliant hands-free operation**:
- When **Foreground "Hey MUSE" service** is toggled ON, Android shows a persistent low-priority notification with an instant **Stop** button.
- You can mute the microphone instantly from Settings or the notification.
- Battery optimization / Doze mode on some phone brands (Xiaomi, Oppo, Vivo, Samsung) may pause long-running foreground services unless you set battery usage to *Unrestricted*.

## Explicit Opt-In Automation

- **Accessibility Service (`MuseAccessibilityService`)**: Off by default. Only reads screen text or performs tap/type/scroll actions when you explicitly ask MUSE. Automatically skips password fields.
- **Notification Listener (`MuseNotificationListenerService`)**: Off by default. Automatically ignores notifications containing OTP or verification code text.
- **Storage Access Framework**: MUSE reads only the specific images or documents you pick using Android's system file picker.
- **API Keys**: `GEMINI_API_KEY` is never bundled inside the APK.
