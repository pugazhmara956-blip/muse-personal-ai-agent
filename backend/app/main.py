"""MUSE FastAPI Backend - Shared AI Brain, Memory, Pairing, and Cross-Device WebSocket Hub."""
import base64
from contextlib import asynccontextmanager
from datetime import datetime, timedelta, timezone
import io
import json
from pathlib import Path
from typing import Any, Dict, List, Optional
import uuid

from fastapi import Depends, FastAPI, Header, HTTPException, Query, WebSocket, WebSocketDisconnect
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse
from fastapi.staticfiles import StaticFiles
import qrcode
from sqlalchemy.orm import Session

from .config import get_settings
from .database import (
    ApprovalRequest,
    Conversation,
    Device,
    FileTransfer,
    Memory,
    Message,
    PairingCode,
    TaskRecord,
    get_db,
    get_session_factory,
    init_engine,
    utcnow,
)
from .gemini_brain import run_muse_turn
from .hub import ConnectedDevice, hub
from .schemas import (
    ApprovalDecision,
    ChatRequest,
    ChatResponse,
    ConversationOut,
    DeviceActionRequest,
    DeviceOut,
    HealthResponse,
    MemoryCreate,
    MemoryOut,
    MemoryUpdate,
    MessageOut,
    PairingCodeCreate,
    PairingCodeOut,
    PairingRedeemRequest,
    PairingRedeemResponse,
    SearchRequest,
    TaskOut,
)
from .security import (
    detect_sensitive_content,
    generate_device_token,
    generate_pairing_code,
    hash_token,
)
from .web_search import active_provider_name, search_web

STATIC_DIR = Path(__file__).resolve().parent.parent / "static"


@asynccontextmanager
async def lifespan(_app: FastAPI):
    settings = get_settings()
    settings.ensure_data_dir()
    init_engine(settings.muse_database_url)
    yield


app = FastAPI(
    title="MUSE Personal Autonomous AI Agent API",
    version="1.0.0",
    lifespan=lifespan,
)

settings = get_settings()
app.add_middleware(
    CORSMiddleware,
    allow_origins=settings.cors_origin_list,
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)


def _make_qr_base64(payload: str) -> str:
    img = qrcode.make(payload)
    buf = io.BytesIO()
    img.save(buf, format="PNG")
    return base64.b64encode(buf.getvalue()).decode("ascii")


def _extract_bearer(authorization: Optional[str]) -> Optional[str]:
    if not authorization:
        return None
    parts = authorization.split(" ", 1)
    if len(parts) == 2 and parts[0].lower() == "bearer":
        return parts[1].strip()
    return None


def _get_device_by_token(db: Session, token: Optional[str]) -> Optional[Device]:
    if not token:
        return None
    t_hash = hash_token(token)
    return db.query(Device).filter(Device.token_hash == t_hash, Device.is_revoked.is_(False)).first()


def require_device_or_local(
    authorization: Optional[str] = Header(default=None),
    x_muse_pin: Optional[str] = Header(default=None),
    db: Session = Depends(get_db),
) -> Optional[Device]:
    """Authenticate paired devices via Bearer token, or allow local admin access when MUSE_ADMIN_PIN matches/unset."""
    token = _extract_bearer(authorization)
    if token:
        dev = _get_device_by_token(db, token)
        if not dev:
            raise HTTPException(status_code=401, detail="Invalid or revoked device token.")
        dev.last_seen_at = utcnow()
        db.commit()
        return dev

    cfg = get_settings()
    if cfg.muse_admin_pin:
        if x_muse_pin and x_muse_pin == cfg.muse_admin_pin:
            return None
        raise HTTPException(status_code=401, detail="Authentication required: provide device Bearer token or X-MUSE-PIN.")
    return None


# ---------------------------------------------------------------------------
# Health & Info
# ---------------------------------------------------------------------------
@app.get("/api/health", response_model=HealthResponse)
async def health():
    cfg = get_settings()
    return HealthResponse(
        status="ok",
        service="MUSE Backend",
        version="1.0.0",
        gemini_configured=cfg.is_gemini_configured,
        gemini_model=cfg.gemini_model,
        connected_devices=hub.online_count(),
        web_search_provider=active_provider_name(),
    )


# ---------------------------------------------------------------------------
# Chat & Conversations (Shared AI Brain)
# ---------------------------------------------------------------------------
@app.post("/api/chat", response_model=ChatResponse)
async def chat(
    req: ChatRequest,
    db: Session = Depends(get_db),
    device: Optional[Device] = Depends(require_device_or_local),
):
    conv: Optional[Conversation] = None
    if req.conversation_id:
        conv = db.query(Conversation).filter(Conversation.id == req.conversation_id).first()
    if conv is None:
        conv = Conversation(
            id=req.conversation_id or f"conv_{uuid.uuid4().hex[:12]}",
            title=req.message[:60].strip() or "New Conversation",
            language=req.language,
        )
        db.add(conv)
        db.commit()

    user_msg = Message(
        id=f"msg_{uuid.uuid4().hex[:12]}",
        conversation_id=conv.id,
        role="user",
        content=req.message,
        language=req.language,
        device_id=device.id if device else req.device_id,
        metadata_json=json.dumps({"attachments": [a.filename or a.mime_type for a in req.attachments]}),
    )
    db.add(user_msg)
    conv.updated_at = utcnow()
    db.commit()

    result = await run_muse_turn(
        db=db,
        conversation=conv,
        user_message=req.message,
        language=req.language,
        attachments=req.attachments,
        use_web_search=req.use_web_search,
    )

    assistant_msg = Message(
        id=f"msg_{uuid.uuid4().hex[:12]}",
        conversation_id=conv.id,
        role="assistant",
        content=result["reply"],
        language=req.language,
        metadata_json=json.dumps(
            {
                "model": result["model"],
                "tool_events": result["tool_events"],
                "citations": result["citations"],
                "pending_approvals": result["pending_approvals"],
            },
            ensure_ascii=False,
        ),
    )
    db.add(assistant_msg)
    conv.updated_at = utcnow()
    db.commit()

    # Sync new messages to all other connected devices in real time
    await hub.broadcast_event(
        "chat_sync",
        {
            "conversation_id": conv.id,
            "user_message": {"id": user_msg.id, "content": req.message},
            "assistant_message": {"id": assistant_msg.id, "content": result["reply"]},
        },
    )

    return ChatResponse(
        conversation_id=conv.id,
        message_id=assistant_msg.id,
        reply=result["reply"],
        language=req.language,
        model=result["model"],
        tool_events=result["tool_events"],
        pending_approvals=result["pending_approvals"],
        citations=result["citations"],
    )


@app.get("/api/conversations", response_model=List[ConversationOut])
async def list_conversations(
    db: Session = Depends(get_db),
    _auth=Depends(require_device_or_local),
):
    convs = db.query(Conversation).order_by(Conversation.updated_at.desc()).limit(50).all()
    return [
        ConversationOut(
            id=c.id,
            title=c.title,
            language=c.language,
            updated_at=c.updated_at,
            message_count=len(c.messages),
        )
        for c in convs
    ]


@app.get("/api/conversations/{conversation_id}/messages", response_model=List[MessageOut])
async def get_messages(
    conversation_id: str,
    db: Session = Depends(get_db),
    _auth=Depends(require_device_or_local),
):
    conv = db.query(Conversation).filter(Conversation.id == conversation_id).first()
    if not conv:
        raise HTTPException(status_code=404, detail="Conversation not found.")
    return [
        MessageOut(
            id=m.id,
            conversation_id=m.conversation_id,
            role=m.role,
            content=m.content,
            language=m.language,
            device_id=m.device_id,
            metadata=json.loads(m.metadata_json or "{}"),
            created_at=m.created_at,
        )
        for m in conv.messages
    ]


@app.delete("/api/conversations/{conversation_id}")
async def delete_conversation(
    conversation_id: str,
    db: Session = Depends(get_db),
    _auth=Depends(require_device_or_local),
):
    conv = db.query(Conversation).filter(Conversation.id == conversation_id).first()
    if not conv:
        raise HTTPException(status_code=404, detail="Conversation not found.")
    db.delete(conv)
    db.commit()
    return {"ok": True, "deleted_id": conversation_id}


# ---------------------------------------------------------------------------
# Persistent Personal Memory (Protected Against Secrets)
# ---------------------------------------------------------------------------
@app.get("/api/memories", response_model=List[MemoryOut])
async def list_memories(
    category: Optional[str] = Query(default=None),
    q: Optional[str] = Query(default=None),
    db: Session = Depends(get_db),
    _auth=Depends(require_device_or_local),
):
    query = db.query(Memory).order_by(Memory.updated_at.desc())
    if category:
        query = query.filter(Memory.category == category)
    rows = query.all()
    if q:
        ql = q.lower()
        rows = [m for m in rows if ql in m.key.lower() or ql in m.value.lower()]
    return [
        MemoryOut(
            id=m.id,
            category=m.category,
            key=m.key,
            value=m.value,
            source=m.source,
            created_at=m.created_at,
            updated_at=m.updated_at,
        )
        for m in rows
    ]


@app.post("/api/memories", response_model=MemoryOut)
async def create_memory(
    req: MemoryCreate,
    db: Session = Depends(get_db),
    _auth=Depends(require_device_or_local),
):
    is_sensitive, reason = detect_sensitive_content(f"{req.key}={req.value}")
    if is_sensitive:
        raise HTTPException(
            status_code=400,
            detail=f"Refused to save sensitive data ({reason}) to personal memory.",
        )
    mem = Memory(
        id=f"mem_{uuid.uuid4().hex[:12]}",
        category=req.category,
        key=req.key.strip(),
        value=req.value.strip(),
        source=req.source,
    )
    db.add(mem)
    db.commit()
    db.refresh(mem)
    await hub.broadcast_event("memory_updated", {"id": mem.id, "action": "created"})
    return MemoryOut(
        id=mem.id,
        category=mem.category,
        key=mem.key,
        value=mem.value,
        source=mem.source,
        created_at=mem.created_at,
        updated_at=mem.updated_at,
    )


@app.put("/api/memories/{memory_id}", response_model=MemoryOut)
async def update_memory(
    memory_id: str,
    req: MemoryUpdate,
    db: Session = Depends(get_db),
    _auth=Depends(require_device_or_local),
):
    mem = db.query(Memory).filter(Memory.id == memory_id).first()
    if not mem:
        raise HTTPException(status_code=404, detail="Memory not found.")
    new_key = req.key.strip() if req.key is not None else mem.key
    new_val = req.value.strip() if req.value is not None else mem.value
    is_sensitive, reason = detect_sensitive_content(f"{new_key}={new_val}")
    if is_sensitive:
        raise HTTPException(
            status_code=400,
            detail=f"Refused to save sensitive data ({reason}) to personal memory.",
        )
    mem.key = new_key
    mem.value = new_val
    if req.category is not None:
        mem.category = req.category
    mem.updated_at = utcnow()
    db.commit()
    db.refresh(mem)
    await hub.broadcast_event("memory_updated", {"id": mem.id, "action": "updated"})
    return MemoryOut(
        id=mem.id,
        category=mem.category,
        key=mem.key,
        value=mem.value,
        source=mem.source,
        created_at=mem.created_at,
        updated_at=mem.updated_at,
    )


@app.delete("/api/memories/{memory_id}")
async def delete_memory(
    memory_id: str,
    db: Session = Depends(get_db),
    _auth=Depends(require_device_or_local),
):
    mem = db.query(Memory).filter(Memory.id == memory_id).first()
    if not mem:
        raise HTTPException(status_code=404, detail="Memory not found.")
    db.delete(mem)
    db.commit()
    await hub.broadcast_event("memory_updated", {"id": memory_id, "action": "deleted"})
    return {"ok": True, "deleted_id": memory_id}


# ---------------------------------------------------------------------------
# Device Pairing (QR Code + Secure Bearer Token)
# ---------------------------------------------------------------------------
@app.post("/api/pairing/create", response_model=PairingCodeOut)
async def create_pairing_code(
    req: PairingCodeCreate,
    db: Session = Depends(get_db),
    device: Optional[Device] = Depends(require_device_or_local),
):
    cfg = get_settings()
    code = generate_pairing_code()
    expires = datetime.now(timezone.utc) + timedelta(seconds=cfg.pairing_code_ttl_seconds)
    server_url = (req.server_url or cfg.muse_public_url).rstrip("/")

    rec = PairingCode(
        code=code,
        created_by_device_id=device.id if device else None,
        expected_device_type=req.expected_device_type,
        label=req.label,
        expires_at=expires,
    )
    db.add(rec)
    db.commit()

    qr_payload = json.dumps(
        {
            "app": "MUSE",
            "version": 1,
            "server_url": server_url,
            "code": code,
            "label": req.label,
        }
    )
    return PairingCodeOut(
        code=code,
        expires_at=expires,
        server_url=server_url,
        qr_payload=qr_payload,
        qr_png_base64=_make_qr_base64(qr_payload),
    )


@app.post("/api/pairing/redeem", response_model=PairingRedeemResponse)
async def redeem_pairing_code(
    req: PairingRedeemRequest,
    db: Session = Depends(get_db),
):
    norm_code = req.code.strip().upper()
    rec = db.query(PairingCode).filter(PairingCode.code == norm_code).first()
    if not rec:
        raise HTTPException(status_code=404, detail="Invalid pairing code.")
    if rec.is_used:
        raise HTTPException(status_code=409, detail="Pairing code already used.")
    exp = rec.expires_at
    if exp.tzinfo is None:
        exp = exp.replace(tzinfo=timezone.utc)
    if exp < datetime.now(timezone.utc):
        raise HTTPException(status_code=410, detail="Pairing code expired. Generate a new one.")

    rec.is_used = True
    device_id = f"dev_{req.device_type}_{uuid.uuid4().hex[:10]}"
    raw_token = generate_device_token()
    dev = Device(
        id=device_id,
        name=req.device_name.strip(),
        device_type=req.device_type,
        token_hash=hash_token(raw_token),
        capabilities_json=json.dumps(req.capabilities),
        last_seen_at=utcnow(),
    )
    db.add(dev)
    db.commit()

    cfg = get_settings()
    ws_base = cfg.muse_public_url.rstrip("/").replace("https://", "wss://").replace("http://", "ws://")
    return PairingRedeemResponse(
        device_id=device_id,
        device_name=dev.name,
        device_type=dev.device_type,
        device_token=raw_token,
        ws_url=f"{ws_base}/ws",
    )


@app.get("/api/devices", response_model=List[DeviceOut])
async def list_devices(
    db: Session = Depends(get_db),
    _auth=Depends(require_device_or_local),
):
    rows = db.query(Device).order_by(Device.created_at.desc()).all()
    return [
        DeviceOut(
            id=d.id,
            name=d.name,
            device_type=d.device_type,
            capabilities=json.loads(d.capabilities_json or "[]"),
            status=json.loads(d.status_json or "{}"),
            online=hub.is_online(d.id),
            is_revoked=d.is_revoked,
            last_seen_at=d.last_seen_at,
        )
        for d in rows
    ]


@app.delete("/api/devices/{device_id}")
async def disconnect_device(
    device_id: str,
    db: Session = Depends(get_db),
    _auth=Depends(require_device_or_local),
):
    dev = db.query(Device).filter(Device.id == device_id).first()
    if not dev:
        raise HTTPException(status_code=404, detail="Device not found.")
    dev.is_revoked = True
    db.commit()
    await hub.disconnect(device_id)
    return {"ok": True, "revoked_device_id": device_id}


# ---------------------------------------------------------------------------
# Device Actions, Approvals, Tasks & Search
# ---------------------------------------------------------------------------
@app.post("/api/devices/action")
async def dispatch_device_action(
    req: DeviceActionRequest,
    db: Session = Depends(get_db),
    _auth=Depends(require_device_or_local),
):
    task_id = f"task_{uuid.uuid4().hex[:12]}"
    task = TaskRecord(
        id=task_id,
        target_device=req.target_device,
        action=req.action,
        params_json=json.dumps(req.params, ensure_ascii=False),
        status="awaiting_approval" if req.require_approval else "running",
    )
    db.add(task)
    db.commit()

    if req.require_approval:
        apr = ApprovalRequest(
            id=f"apr_{uuid.uuid4().hex[:12]}",
            task_id=task_id,
            target_device=req.target_device,
            action=req.action,
            reason=req.reason or f"User confirmation required for {req.action}",
            risk_level="high",
            details_json=json.dumps(req.params, ensure_ascii=False),
            status="pending",
        )
        db.add(apr)
        db.commit()
        await hub.broadcast_event(
            "approval_requested",
            {"approval_id": apr.id, "task_id": task_id, "target_device": req.target_device, "action": req.action},
        )
        return {"ok": False, "awaiting_approval": True, "approval_id": apr.id, "task_id": task_id}

    res = await hub.send_action(
        target_type=req.target_device,
        task_id=task_id,
        action=req.action,
        params=req.params,
        timeout=get_settings().device_action_timeout_seconds,
    )
    task.status = "completed" if res.get("ok") else "failed"
    task.result_json = json.dumps(res, ensure_ascii=False)
    task.error_message = res.get("error") if not res.get("ok") else None
    db.commit()
    return {"task_id": task_id, "status": task.status, "result": res}


@app.get("/api/approvals")
async def list_approvals(
    status: str = Query(default="pending"),
    db: Session = Depends(get_db),
    _auth=Depends(require_device_or_local),
):
    rows = db.query(ApprovalRequest).filter(ApprovalRequest.status == status).order_by(ApprovalRequest.created_at.desc()).all()
    return [
        {
            "id": a.id,
            "task_id": a.task_id,
            "target_device": a.target_device,
            "action": a.action,
            "reason": a.reason,
            "risk_level": a.risk_level,
            "details": json.loads(a.details_json or "{}"),
            "status": a.status,
            "created_at": a.created_at.isoformat(),
        }
        for a in rows
    ]


@app.post("/api/approvals/{approval_id}/decide")
async def decide_approval(
    approval_id: str,
    decision: ApprovalDecision,
    db: Session = Depends(get_db),
    _auth=Depends(require_device_or_local),
):
    apr = db.query(ApprovalRequest).filter(ApprovalRequest.id == approval_id).first()
    if not apr:
        raise HTTPException(status_code=404, detail="Approval request not found.")
    if apr.status != "pending":
        raise HTTPException(status_code=409, detail=f"Approval already {apr.status}.")

    apr.status = "approved" if decision.approved else "rejected"
    apr.resolved_at = utcnow()
    task = db.query(TaskRecord).filter(TaskRecord.id == apr.task_id).first() if apr.task_id else None

    if not decision.approved:
        if task:
            task.status = "rejected"
            task.error_message = decision.note or "Rejected by user."
        db.commit()
        return {"ok": True, "status": "rejected"}

    params = json.loads(apr.details_json or "{}")
    params["_user_approved"] = True
    if task:
        task.status = "running"
    db.commit()

    res = await hub.send_action(
        target_type=apr.target_device,
        task_id=apr.task_id or approval_id,
        action=apr.action,
        params=params,
        timeout=get_settings().device_action_timeout_seconds,
    )
    if task:
        task.status = "completed" if res.get("ok") else "failed"
        task.result_json = json.dumps(res, ensure_ascii=False)
        task.error_message = res.get("error") if not res.get("ok") else None
        db.commit()
    return {"ok": bool(res.get("ok")), "status": task.status if task else "done", "result": res}


@app.get("/api/tasks", response_model=List[TaskOut])
async def list_tasks(
    limit: int = Query(default=50, ge=1, le=200),
    db: Session = Depends(get_db),
    _auth=Depends(require_device_or_local),
):
    rows = db.query(TaskRecord).order_by(TaskRecord.created_at.desc()).limit(limit).all()
    return [
        TaskOut(
            id=t.id,
            conversation_id=t.conversation_id,
            target_device=t.target_device,
            action=t.action,
            params=json.loads(t.params_json or "{}"),
            status=t.status,
            result=json.loads(t.result_json or "{}"),
            error_message=t.error_message,
            created_at=t.created_at,
            updated_at=t.updated_at,
        )
        for t in rows
    ]


@app.post("/api/search")
async def api_search(
    req: SearchRequest,
    _auth=Depends(require_device_or_local),
):
    return await search_web(req.query, max_results=req.max_results)


@app.post("/api/files/transfer")
async def request_file_transfer(
    filename: str,
    mime_type: str = "application/octet-stream",
    size_bytes: int = 0,
    target_device_id: Optional[str] = None,
    db: Session = Depends(get_db),
    device: Optional[Device] = Depends(require_device_or_local),
):
    ft = FileTransfer(
        id=f"ft_{uuid.uuid4().hex[:12]}",
        sender_device_id=device.id if device else None,
        target_device_id=target_device_id,
        filename=Path(filename).name,
        mime_type=mime_type,
        size_bytes=size_bytes,
        status="awaiting_approval",
    )
    db.add(ft)
    db.commit()
    await hub.broadcast_event(
        "file_transfer_requested",
        {"id": ft.id, "filename": ft.filename, "size_bytes": ft.size_bytes},
    )
    return {"ok": True, "transfer_id": ft.id, "status": ft.status}


# ---------------------------------------------------------------------------
# WebSocket Endpoint (Android, Windows Agent, Chrome Extension, Web Dashboard)
# ---------------------------------------------------------------------------
@app.websocket("/ws")
async def websocket_endpoint(websocket: WebSocket):
    await websocket.accept()
    token = websocket.query_params.get("token")
    client_type = websocket.query_params.get("device_type", "web")
    client_name = websocket.query_params.get("device_name", f"MUSE-{client_type}")

    session_factory = get_session_factory()
    db = session_factory()
    device_id: Optional[str] = None
    capabilities: List[str] = []

    try:
        # Allow token via query param OR first auth message
        dev = _get_device_by_token(db, token)
        if not dev and not token:
            raw = await websocket.receive_text()
            msg = json.loads(raw)
            if msg.get("type") == "auth":
                dev = _get_device_by_token(db, msg.get("token"))
                client_type = msg.get("device_type", client_type)
                client_name = msg.get("device_name", client_name)
                capabilities = msg.get("capabilities", [])

        cfg = get_settings()
        if dev:
            device_id = dev.id
            client_name = dev.name
            client_type = dev.device_type
            capabilities = capabilities or json.loads(dev.capabilities_json or "[]")
            dev.last_seen_at = utcnow()
            db.commit()
        elif not cfg.muse_admin_pin and client_type == "web":
            device_id = f"dev_web_{uuid.uuid4().hex[:8]}"
        else:
            await websocket.send_text(json.dumps({"type": "error", "error": "Unauthorized device token."}))
            await websocket.close(code=4401)
            return

        connected = ConnectedDevice(
            device_id=device_id,
            device_name=client_name,
            device_type=client_type,
            websocket=websocket,
            capabilities=capabilities,
        )
        await hub.connect(connected)
        await websocket.send_text(
            json.dumps({"type": "connected", "device_id": device_id, "device_type": client_type})
        )

        while True:
            raw = await websocket.receive_text()
            data = json.loads(raw)
            msg_type = data.get("type")

            if msg_type == "ping":
                await websocket.send_text(json.dumps({"type": "pong"}))
            elif msg_type == "action_result":
                req_id = data.get("request_id", "")
                await hub.resolve_rpc(req_id, data.get("result") or {"ok": False, "error": "Empty result"})
            elif msg_type == "status_update":
                status_payload = data.get("status") or {}
                await hub.update_status(device_id, status_payload)
                if dev:
                    dev.status_json = json.dumps(status_payload, ensure_ascii=False)
                    dev.last_seen_at = utcnow()
                    db.commit()
            elif msg_type == "capabilities":
                caps = data.get("capabilities") or []
                connected.capabilities = caps
                if dev:
                    dev.capabilities_json = json.dumps(caps)
                    db.commit()
    except WebSocketDisconnect:
        pass
    except Exception:
        pass
    finally:
        if device_id:
            await hub.disconnect(device_id)
        db.close()


# ---------------------------------------------------------------------------
# Built-in Futuristic Web Dashboard (Static)
# ---------------------------------------------------------------------------
if STATIC_DIR.exists():
    app.mount("/static", StaticFiles(directory=str(STATIC_DIR)), name="static")


@app.get("/")
async def serve_dashboard():
    index_file = STATIC_DIR / "index.html"
    if index_file.exists():
        return FileResponse(str(index_file))
    return {"message": "MUSE Backend is running. Visit /docs for the interactive API."}
