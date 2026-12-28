"""Configuration loader for the MUSE Windows 11 Agent."""
import os
from dataclasses import dataclass
from pathlib import Path
from dotenv import load_dotenv

load_dotenv(Path(__file__).resolve().parent.parent / ".env")
load_dotenv()


@dataclass
class AgentConfig:
    backend_url: str = os.getenv("MUSE_BACKEND_URL", "http://127.0.0.1:8000").rstrip("/")
    device_token: str = os.getenv("MUSE_DEVICE_TOKEN", "").strip()
    device_name: str = os.getenv("MUSE_WINDOWS_DEVICE_NAME", "MUSE-Windows-Laptop")
    chrome_bridge_host: str = os.getenv("MUSE_CHROME_BRIDGE_HOST", "127.0.0.1")
    chrome_bridge_port: int = int(os.getenv("MUSE_CHROME_BRIDGE_PORT", "8765"))
    workspace_dir: Path = Path(os.getenv("MUSE_WORKSPACE_DIR", "./muse_workspace")).resolve()
    allow_safe_commands: bool = os.getenv("MUSE_ALLOW_SAFE_COMMANDS", "true").lower() == "true"

    @property
    def ws_url(self) -> str:
        base = self.backend_url.replace("https://", "wss://").replace("http://", "ws://")
        return f"{base}/ws"
