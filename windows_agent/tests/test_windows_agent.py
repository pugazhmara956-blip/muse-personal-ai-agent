"""Unit tests for MUSE Windows 11 Agent."""
import sys
from pathlib import Path
import pytest

ROOT = Path(__file__).resolve().parent.parent.parent
sys.path.insert(0, str(ROOT))

from windows_agent.config import AgentConfig
from windows_agent.executor import WindowsExecutor
from windows_agent.safety import classify_command, resolve_safe_path


def test_command_safety_classification():
    assert classify_command("dir")[0] == "safe"
    assert classify_command("git status")[0] == "safe"
    assert classify_command("format C:")[0] == "blocked"
    assert classify_command("rm -rf /")[0] == "blocked"
    assert classify_command("git status && whoami")[0] == "requires_approval"
    assert classify_command("pip install somepkg")[0] == "requires_approval"


def test_workspace_path_guard(tmp_path):
    ws = tmp_path / "workspace"
    ws.mkdir()
    ok = resolve_safe_path("notes/todo.txt", ws)
    assert str(ok).startswith(str(ws.resolve()))
    with pytest.raises(PermissionError):
        resolve_safe_path("../../etc/passwd", ws)


def test_executor_file_doc_and_python_script(tmp_path):
    cfg = AgentConfig(workspace_dir=tmp_path / "ws")
    ex = WindowsExecutor(cfg)

    status = ex.execute("get_system_status", {})
    assert status["ok"] is True

    mk = ex.execute("create_folder", {"path": "demo"})
    assert mk["ok"] is True

    wr = ex.execute("write_file", {"path": "demo/hello.txt", "content": "Vanakkam MUSE"})
    assert wr["ok"] is True

    rd = ex.execute("read_file", {"path": "demo/hello.txt"})
    assert rd["ok"] is True
    assert "Vanakkam MUSE" in rd["content"]

    ls = ex.execute("list_files", {"path": "demo"})
    assert ls["ok"] is True
    assert any(e["name"] == "hello.txt" for e in ls["entries"])

    doc = ex.execute("create_document", {"filename": "report.md", "title": "Summary", "body": "All good."})
    assert doc["ok"] is True

    py = ex.execute("run_python_script", {"script_code": "print(21 * 2)"})
    assert py["ok"] is True
    assert "42" in py["stdout"]

    # Deleting without approval flag must be rejected
    denied = ex.execute("delete_file", {"path": "demo/hello.txt"})
    assert denied["ok"] is False
    assert denied.get("requires_approval") is True
