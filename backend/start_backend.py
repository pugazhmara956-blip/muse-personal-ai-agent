"""Launcher script for the MUSE FastAPI backend."""
from pathlib import Path
import sys
import uvicorn

# Ensure repo root or backend dir is importable regardless of cwd
BACKEND_DIR = Path(__file__).resolve().parent
if str(BACKEND_DIR) not in sys.path:
    sys.path.insert(0, str(BACKEND_DIR))

from app.config import get_settings


def main() -> None:
    settings = get_settings()
    uvicorn.run(
        "app.main:app",
        host=settings.muse_host,
        port=settings.muse_port,
        reload=False,
        log_level="info",
    )


if __name__ == "__main__":
    main()
