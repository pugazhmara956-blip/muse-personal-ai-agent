"""Automated tests for MUSE FastAPI backend."""
import os
import sys
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import MagicMock, patch

import pytest
from fastapi.testclient import TestClient

BACKEND_DIR = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(BACKEND_DIR))

os.environ["MUSE_DATABASE_URL"] = "sqlite:///./test_muse.db"
os.environ["GEMINI_API_KEY"] = ""
os.environ["MUSE_ADMIN_PIN"] = ""

from app.config import get_settings
from app.database import init_engine
from app.main import app
from app.security import detect_sensitive_content, encrypt_payload, decrypt_payload


@pytest.fixture(autouse=True)
def setup_test_db(tmp_path):
    db_file = tmp_path / "muse_test.db"
    os.environ["MUSE_DATABASE_URL"] = f"sqlite:///{db_file}"
    get_settings.cache_clear()
    init_engine(os.environ["MUSE_DATABASE_URL"])
    yield
    get_settings.cache_clear()


def test_health_endpoint():
    with TestClient(app) as client:
        r = client.get("/api/health")
        assert r.status_code == 200
        data = r.json()
        assert data["status"] == "ok"
        assert data["service"] == "MUSE Backend"
        assert data["gemini_configured"] is False


def test_sensitive_data_filter():
    assert detect_sensitive_content("password=supersecret")[0] is True
    assert detect_sensitive_content("AIzaSyA12345678901234567890123456789")[0] is True
    assert detect_sensitive_content("ghp_12345678901234567890123456789012")[0] is True
    assert detect_sensitive_content("User prefers Tamil and English")[0] is False


def test_encryption_roundtrip():
    secret = "unit-test-secret-key"
    cipher = encrypt_payload("hello muse", secret)
    assert cipher != "hello muse"
    assert decrypt_payload(cipher, secret) == "hello muse"


def test_memory_crud_and_secret_block():
    with TestClient(app) as client:
        # Should block sensitive memory
        bad = client.post(
            "/api/memories",
            json={"category": "note", "key": "api_key", "value": "AIzaSyA12345678901234567890123456789"},
        )
        assert bad.status_code == 400

        # Create valid memory
        created = client.post(
            "/api/memories",
            json={"category": "language", "key": "preferred_language", "value": "Tamil and English"},
        )
        assert created.status_code == 200
        mem_id = created.json()["id"]

        # List & search
        listed = client.get("/api/memories?q=Tamil")
        assert listed.status_code == 200
        assert len(listed.json()) == 1

        # Update
        updated = client.put(
            f"/api/memories/{mem_id}",
            json={"value": "English primary, Tamil secondary"},
        )
        assert updated.status_code == 200
        assert "English primary" in updated.json()["value"]

        # Delete
        deleted = client.delete(f"/api/memories/{mem_id}")
        assert deleted.status_code == 200
        assert client.get("/api/memories").json() == []


def test_qr_pairing_and_device_revocation():
    with TestClient(app) as client:
        pair = client.post("/api/pairing/create", json={"label": "Test Phone"})
        assert pair.status_code == 200
        pdata = pair.json()
        assert "-" in pdata["code"]
        assert pdata["qr_png_base64"] is not None

        # Redeem once
        redeem = client.post(
            "/api/pairing/redeem",
            json={
                "code": pdata["code"],
                "device_name": "Pixel 9",
                "device_type": "android",
                "capabilities": ["voice", "accessibility"],
            },
        )
        assert redeem.status_code == 200
        token = redeem.json()["device_token"]
        dev_id = redeem.json()["device_id"]
        assert token.startswith("muse_")

        # Cannot reuse same code
        reuse = client.post(
            "/api/pairing/redeem",
            json={"code": pdata["code"], "device_name": "Second", "device_type": "android"},
        )
        assert reuse.status_code == 409

        # Authenticated device request works
        devs = client.get("/api/devices", headers={"Authorization": f"Bearer {token}"})
        assert devs.status_code == 200
        assert any(d["id"] == dev_id for d in devs.json())

        # Revoke device
        rev = client.delete(f"/api/devices/{dev_id}")
        assert rev.status_code == 200

        # Revoked token fails
        fail = client.get("/api/devices", headers={"Authorization": f"Bearer {token}"})
        assert fail.status_code == 401


def test_chat_unconfigured_guidance():
    with TestClient(app) as client:
        r = client.post("/api/chat", json={"message": "Hello MUSE", "language": "en"})
        assert r.status_code == 200
        data = r.json()
        assert "GEMINI_API_KEY" in data["reply"]
        assert data["model"] == "unconfigured"


def test_chat_with_mocked_gemini_tool_loop():
    os.environ["GEMINI_API_KEY"] = "test-fake-key-for-mock"
    get_settings.cache_clear()

    first_interaction = SimpleNamespace(
        id="int_1",
        output_text=None,
        steps=[
            SimpleNamespace(
                type="function_call",
                id="call_1",
                name="save_memory",
                arguments={"category": "preference", "key": "theme", "value": "dark blue"},
            )
        ],
    )
    second_interaction = SimpleNamespace(
        id="int_2",
        output_text="Got it! I saved your dark blue theme preference.",
        steps=[
            SimpleNamespace(
                type="model_output",
                content=[SimpleNamespace(text="Got it!", annotations=[])],
            )
        ],
    )

    mock_client = MagicMock()
    mock_client.interactions.create.side_effect = [first_interaction, second_interaction]

    with patch("google.genai.Client", return_value=mock_client):
        with TestClient(app) as client:
            r = client.post("/api/chat", json={"message": "Remember I like dark blue theme"})
            assert r.status_code == 200
            data = r.json()
            assert "dark blue" in data["reply"]
            assert len(data["tool_events"]) == 1
            assert data["tool_events"][0]["tool"] == "save_memory"
            assert data["tool_events"][0]["status"] == "completed"

            # Verify memory persisted
            mems = client.get("/api/memories").json()
            assert any(m["key"] == "theme" and m["value"] == "dark blue" for m in mems)

    os.environ["GEMINI_API_KEY"] = ""
    get_settings.cache_clear()
