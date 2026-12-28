"""Safety checks, destructive-operation detection, and path guardrails for Windows 11 Agent."""
import re
from pathlib import Path
from typing import Tuple

# Hard-blocked dangerous patterns (NEVER execute automatically)
_BLOCKED_COMMAND_PATTERNS = [
    re.compile(r"(?i)\bformat\s+[a-z]:"),
    re.compile(r"(?i)\brmdir\s+/s\s+/q\s+[a-z]:\\?\s*$"),
    re.compile(r"(?i)\brm\s+-rf\s+/\s*$"),
    re.compile(r"(?i)\bdiskpart\b"),
    re.compile(r"(?i)\bbcdedit\b"),
    re.compile(r"(?i)\breg\s+delete\s+hklm"),
    re.compile(r"(?i)\bshutdown\s+/(s|r|p)\b"),
    re.compile(r"(?i)invoke-expression|iex\s*\("),
    re.compile(r"(?i)\bcipher\s+/w:"),
]

# Commands allowed without extra confirmation when MUSE_ALLOW_SAFE_COMMANDS=true
_SAFE_COMMAND_PREFIXES = (
    "dir",
    "ls",
    "pwd",
    "cd",
    "echo",
    "whoami",
    "hostname",
    "python --version",
    "python3 --version",
    "node --version",
    "npm --version",
    "git status",
    "git log",
    "git diff",
    "git branch",
    "pip list",
    "systeminfo",
    "ipconfig",
    "tasklist",
)


def classify_command(command: str) -> Tuple[str, str]:
    """Return ('blocked' | 'safe' | 'requires_approval', reason)."""
    cmd = (command or "").strip()
    if not cmd:
        return "blocked", "Empty command."
    for pat in _BLOCKED_COMMAND_PATTERNS:
        if pat.search(cmd):
            return "blocked", "Command matches a destructive system-level blocklist pattern."
    lowered = cmd.lower()
    if any(lowered == p or lowered.startswith(p + " ") for p in _SAFE_COMMAND_PREFIXES):
        # Reject shell chaining attempts inside "safe" prefix
        if any(tok in cmd for tok in (";", "&&", "||", "`", "$(", ">", "|")):
            return "requires_approval", "Command contains chaining/redirection operators."
        return "safe", "Read-only / informational command."
    return "requires_approval", "Command can modify files or system state and requires approval."


def is_safe_workspace_path(target_path: Path, workspace_dir: Path) -> bool:
    """Verify target path resolves inside the allowed workspace directory."""
    try:
        resolved_target = target_path.resolve()
        resolved_ws = workspace_dir.resolve()
        return resolved_target == resolved_ws or resolved_ws in resolved_target.parents
    except Exception:
        return False


def resolve_safe_path(raw_path: str, workspace_dir: Path, allow_outside: bool = False) -> Path:
    workspace_dir.mkdir(parents=True, exist_ok=True)
    p = Path(raw_path)
    resolved = p.resolve() if p.is_absolute() else (workspace_dir / p).resolve()
    if not allow_outside and not is_safe_workspace_path(resolved, workspace_dir):
        raise PermissionError(
            f"Path '{raw_path}' is outside the MUSE workspace ({workspace_dir}). "
            "Approve explicit access or place files inside the workspace."
        )
    return resolved
