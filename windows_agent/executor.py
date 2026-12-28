"""Action executor for the MUSE Windows 11 Agent."""
import base64
from datetime import datetime, timezone
import io
import os
from pathlib import Path
import platform
import shutil
import subprocess
import sys
import tempfile
from typing import Any, Dict, List
import webbrowser

try:
    import psutil
except ImportError:
    psutil = None

from .config import AgentConfig
from .safety import classify_command, resolve_safe_path

# Friendly Windows application aliases
APP_ALIASES: Dict[str, List[str]] = {
    "chrome": ["chrome", "google chrome", r"C:\Program Files\Google\Chrome\Application\chrome.exe"],
    "google chrome": ["chrome", r"C:\Program Files\Google\Chrome\Application\chrome.exe"],
    "edge": ["msedge"],
    "notepad": ["notepad"],
    "calculator": ["calc"],
    "calc": ["calc"],
    "explorer": ["explorer"],
    "file explorer": ["explorer"],
    "vscode": ["code"],
    "vs code": ["code"],
    "cmd": ["cmd"],
    "powershell": ["powershell"],
    "terminal": ["wt", "powershell"],
    "paint": ["mspaint"],
    "task manager": ["taskmgr"],
}


class WindowsExecutor:
    def __init__(self, config: AgentConfig) -> None:
        self.config = config
        self.config.workspace_dir.mkdir(parents=True, exist_ok=True)

    def execute(self, action: str, params: Dict[str, Any]) -> Dict[str, Any]:
        handler = getattr(self, f"_act_{action}", None)
        if not handler:
            return {"ok": False, "error": f"Unsupported Windows agent action: '{action}'"}
        try:
            return handler(params or {})
        except PermissionError as exc:
            return {"ok": False, "error": str(exc), "permission_denied": True}
        except Exception as exc:
            return {"ok": False, "error": f"{type(exc).__name__}: {exc}"}

    def get_system_status(self) -> Dict[str, Any]:
        info: Dict[str, Any] = {
            "os": f"{platform.system()} {platform.release()}",
            "hostname": platform.node(),
            "python": platform.python_version(),
            "workspace": str(self.config.workspace_dir),
            "timestamp": datetime.now(timezone.utc).isoformat(),
        }
        if psutil:
            mem = psutil.virtual_memory()
            disk = psutil.disk_usage(str(self.config.workspace_dir))
            batt = psutil.sensors_battery()
            info.update(
                {
                    "cpu_percent": psutil.cpu_percent(interval=0.1),
                    "memory_percent": mem.percent,
                    "memory_available_gb": round(mem.available / (1024**3), 2),
                    "disk_free_gb": round(disk.free / (1024**3), 2),
                    "battery_percent": round(batt.percent, 1) if batt else None,
                    "battery_plugged": batt.power_plugged if batt else None,
                }
            )
        return info

    def _act_get_system_status(self, _params: Dict[str, Any]) -> Dict[str, Any]:
        return {"ok": True, "status": self.get_system_status()}

    def _act_open_website(self, params: Dict[str, Any]) -> Dict[str, Any]:
        url = str(params.get("url", "")).strip()
        if not url:
            return {"ok": False, "error": "Missing 'url' parameter."}
        if not url.startswith(("http://", "https://")):
            url = "https://" + url
        opened = webbrowser.open(url)
        return {"ok": bool(opened), "url": url}

    def _act_launch_app(self, params: Dict[str, Any]) -> Dict[str, Any]:
        app_name = str(params.get("app_name", "")).strip()
        if not app_name:
            return {"ok": False, "error": "Missing 'app_name' parameter."}
        candidates = APP_ALIASES.get(app_name.lower(), [app_name])
        for cand in candidates:
            if shutil.which(cand) or Path(cand).exists():
                subprocess.Popen([cand], shell=False)
                return {"ok": True, "launched": cand, "app_name": app_name}
        # Windows Start-menu fallback
        if platform.system() == "Windows":
            os.startfile(app_name)  # type: ignore[attr-defined]
            return {"ok": True, "launched": app_name}
        return {"ok": False, "error": f"Application '{app_name}' not found on PATH."}

    def _act_close_app(self, params: Dict[str, Any]) -> Dict[str, Any]:
        app_name = str(params.get("app_name", "")).strip().lower()
        if not app_name:
            return {"ok": False, "error": "Missing 'app_name' parameter."}
        if not psutil:
            return {"ok": False, "error": "psutil is required to safely close applications."}
        closed = []
        for proc in psutil.process_iter(["pid", "name"]):
            pname = (proc.info.get("name") or "").lower()
            if app_name in pname:
                try:
                    proc.terminate()
                    closed.append(f"{proc.info['name']} (PID {proc.info['pid']})")
                except Exception:
                    continue
        if not closed:
            return {"ok": False, "error": f"No running process matched '{app_name}'."}
        return {"ok": True, "terminated": closed}

    def _act_list_files(self, params: Dict[str, Any]) -> Dict[str, Any]:
        raw_path = str(params.get("path", ".")).strip() or "."
        folder = resolve_safe_path(raw_path, self.config.workspace_dir, allow_outside=bool(params.get("_user_approved")))
        if not folder.exists() or not folder.is_dir():
            return {"ok": False, "error": f"Folder does not exist: {folder}"}
        entries = []
        for item in sorted(folder.iterdir(), key=lambda p: (not p.is_dir(), p.name.lower()))[:200]:
            entries.append(
                {
                    "name": item.name,
                    "type": "dir" if item.is_dir() else "file",
                    "size_bytes": item.stat().st_size if item.is_file() else None,
                    "path": str(item),
                }
            )
        return {"ok": True, "directory": str(folder), "entries": entries}

    def _act_create_folder(self, params: Dict[str, Any]) -> Dict[str, Any]:
        raw_path = str(params.get("path", "")).strip()
        if not raw_path:
            return {"ok": False, "error": "Missing 'path' parameter."}
        folder = resolve_safe_path(raw_path, self.config.workspace_dir, allow_outside=bool(params.get("_user_approved")))
        folder.mkdir(parents=True, exist_ok=True)
        return {"ok": True, "created_folder": str(folder)}

    def _act_read_file(self, params: Dict[str, Any]) -> Dict[str, Any]:
        raw_path = str(params.get("path", "")).strip()
        if not raw_path:
            return {"ok": False, "error": "Missing 'path' parameter."}
        target = resolve_safe_path(raw_path, self.config.workspace_dir, allow_outside=bool(params.get("_user_approved")))
        if not target.exists() or not target.is_file():
            return {"ok": False, "error": f"File not found: {target}"}
        max_chars = int(params.get("max_chars", 20000))
        content = target.read_text(encoding="utf-8", errors="replace")[:max_chars]
        return {"ok": True, "path": str(target), "content": content, "truncated": target.stat().st_size > max_chars}

    def _act_write_file(self, params: Dict[str, Any]) -> Dict[str, Any]:
        raw_path = str(params.get("path", "")).strip()
        content = str(params.get("content", ""))
        if not raw_path:
            return {"ok": False, "error": "Missing 'path' parameter."}
        target = resolve_safe_path(raw_path, self.config.workspace_dir, allow_outside=bool(params.get("_user_approved")))
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(content, encoding="utf-8")
        return {"ok": True, "path": str(target), "bytes_written": len(content.encode("utf-8"))}

    def _act_delete_file(self, params: Dict[str, Any]) -> Dict[str, Any]:
        if not params.get("_user_approved"):
            return {"ok": False, "error": "Deleting files requires explicit user approval.", "requires_approval": True}
        raw_path = str(params.get("path", "")).strip()
        if not raw_path:
            return {"ok": False, "error": "Missing 'path' parameter."}
        target = resolve_safe_path(raw_path, self.config.workspace_dir, allow_outside=False)
        if not target.exists():
            return {"ok": False, "error": f"Path not found: {target}"}
        if target.is_dir():
            shutil.rmtree(target)
        else:
            target.unlink()
        return {"ok": True, "deleted": str(target)}

    def _act_create_document(self, params: Dict[str, Any]) -> Dict[str, Any]:
        filename = str(params.get("filename", "muse_document.md")).strip()
        title = str(params.get("title", "MUSE Document")).strip()
        body = str(params.get("body", "")).strip()
        target = resolve_safe_path(filename, self.config.workspace_dir)
        target.parent.mkdir(parents=True, exist_ok=True)

        if target.suffix.lower() == ".docx":
            try:
                from docx import Document
                doc = Document()
                doc.add_heading(title, level=1)
                for para in body.split("\n\n"):
                    doc.add_paragraph(para)
                doc.save(str(target))
                return {"ok": True, "path": str(target), "format": "docx"}
            except ImportError:
                target = target.with_suffix(".md")

        md_text = f"# {title}\n\n{body}\n"
        target.write_text(md_text, encoding="utf-8")
        return {"ok": True, "path": str(target), "format": target.suffix.lstrip(".") or "txt"}

    def _act_search_project_files(self, params: Dict[str, Any]) -> Dict[str, Any]:
        query = str(params.get("query", "")).strip().lower()
        root = resolve_safe_path(str(params.get("path", ".")), self.config.workspace_dir, allow_outside=bool(params.get("_user_approved")))
        matches: List[str] = []
        for path in root.rglob("*"):
            if len(matches) >= 50:
                break
            if any(part in {".git", "node_modules", "__pycache__", ".venv"} for part in path.parts):
                continue
            if path.is_file() and (not query or query in path.name.lower()):
                matches.append(str(path))
        return {"ok": True, "root": str(root), "matches": matches}

    def _act_run_python_script(self, params: Dict[str, Any]) -> Dict[str, Any]:
        script_code = params.get("script_code")
        script_path = params.get("script_path")
        timeout = min(int(params.get("timeout_seconds", 20)), 60)

        if script_path:
            target = resolve_safe_path(str(script_path), self.config.workspace_dir)
            cmd = [sys.executable, str(target)]
            tmp_file = None
        elif script_code:
            fd, tmp_name = tempfile.mkstemp(suffix=".py", prefix="muse_", dir=str(self.config.workspace_dir))
            os.close(fd)
            tmp_file = Path(tmp_name)
            tmp_file.write_text(str(script_code), encoding="utf-8")
            cmd = [sys.executable, str(tmp_file)]
        else:
            return {"ok": False, "error": "Provide either 'script_code' or 'script_path'."}

        try:
            proc = subprocess.run(
                cmd,
                cwd=str(self.config.workspace_dir),
                capture_output=True,
                text=True,
                timeout=timeout,
            )
            return {
                "ok": proc.returncode == 0,
                "returncode": proc.returncode,
                "stdout": proc.stdout[:12000],
                "stderr": proc.stderr[:8000],
            }
        finally:
            if tmp_file and tmp_file.exists() and not params.get("keep_script"):
                try:
                    tmp_file.unlink()
                except Exception:
                    pass

    def _act_run_terminal_command(self, params: Dict[str, Any]) -> Dict[str, Any]:
        command = str(params.get("command", "")).strip()
        verdict, reason = classify_command(command)
        if verdict == "blocked":
            return {"ok": False, "error": f"Blocked: {reason}"}
        if verdict == "requires_approval" and not params.get("_user_approved"):
            return {"ok": False, "requires_approval": True, "error": f"Approval required: {reason}"}
        if verdict == "safe" and not self.config.allow_safe_commands and not params.get("_user_approved"):
            return {"ok": False, "requires_approval": True, "error": "Safe commands are disabled by config."}

        proc = subprocess.run(
            command,
            shell=True,
            cwd=str(self.config.workspace_dir),
            capture_output=True,
            text=True,
            timeout=min(int(params.get("timeout_seconds", 20)), 60),
        )
        return {
            "ok": proc.returncode == 0,
            "returncode": proc.returncode,
            "stdout": proc.stdout[:12000],
            "stderr": proc.stderr[:8000],
        }

    def _act_capture_screenshot(self, _params: Dict[str, Any]) -> Dict[str, Any]:
        try:
            import mss
            from PIL import Image

            with mss.mss() as sct:
                monitor = sct.monitors[1] if len(sct.monitors) > 1 else sct.monitors[0]
                shot = sct.grab(monitor)
                img = Image.frombytes("RGB", shot.size, shot.bgra, "raw", "BGRX")
                img.thumbnail((1280, 720))
                buf = io.BytesIO()
                img.save(buf, format="PNG")
                out_dir = self.config.workspace_dir / "screenshots"
                out_dir.mkdir(exist_ok=True)
                file_path = out_dir / f"muse_{datetime.now().strftime('%Y%m%d_%H%M%S')}.png"
                file_path.write_bytes(buf.getvalue())
                return {
                    "ok": True,
                    "path": str(file_path),
                    "width": img.width,
                    "height": img.height,
                    "image_base64": base64.b64encode(buf.getvalue()).decode("ascii"),
                }
        except Exception as exc:
            return {"ok": False, "error": f"Screenshot unavailable in current display session: {exc}"}
