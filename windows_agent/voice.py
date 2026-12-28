"""Optional local voice assistant module for Windows 11 (English & Tamil support)."""
from typing import Callable, Optional


class WindowsVoiceAssistant:
    """Provides local wake-phrase/STT/TTS hooks when optional audio libraries are installed."""

    def __init__(self, wake_phrase: str = "hey muse", language: str = "en-IN", rate: int = 175) -> None:
        self.wake_phrase = wake_phrase.lower()
        self.language = language
        self.rate = rate
        self.muted = False
        self._tts = None
        try:
            import pyttsx3  # type: ignore
            self._tts = pyttsx3.init()
            self._tts.setProperty("rate", rate)
        except Exception:
            self._tts = None

    def set_muted(self, muted: bool) -> None:
        self.muted = muted

    def speak(self, text: str) -> bool:
        if not self._tts or not text.strip():
            return False
        self._tts.say(text)
        self._tts.runAndWait()
        return True

    def listen_once(self, on_transcript: Optional[Callable[[str], None]] = None) -> Optional[str]:
        if self.muted:
            return None
        try:
            import speech_recognition as sr  # type: ignore
        except ImportError:
            return None
        recognizer = sr.Recognizer()
        with sr.Microphone() as source:
            audio = recognizer.listen(source, timeout=5, phrase_time_limit=12)
        try:
            text = recognizer.recognize_google(audio, language=self.language)
            if on_transcript and text:
                on_transcript(text)
            return text
        except Exception:
            return None
