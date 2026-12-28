"""Pydantic v2 API schemas for MUSE backend."""
from datetime import datetime
from typing import Any, Dict, List, Literal, Optional
from pydantic import BaseModel, Field


class HealthResponse(BaseModel):
    status: str = "ok"
    service: str = "MUSE Backend"
    version: str = "1.0.0"
    gemini_configured: bool
    gemini_model: str
    connected_devices: int
    web_search_provider: str


class AttachmentInput(BaseModel):
    mime_type: str
    data_base64: str
    filename: Optional[str] = None


class ChatRequest(BaseModel):
    message: str = Field(..., min_length=1, max_length=20000)
    conversation_id: Optional[str] = None
    language: Literal["auto", "en", "ta"] = "auto"
    device_id: Optional[str] = None
    attachments: List[AttachmentInput] = Field(default_factory=list)
    use_web_search: bool = True


class ToolEvent(BaseModel):
    tool: str
    target_device: str
    arguments: Dict[str, Any] = Field(default_factory=dict)
    status: str
    result: Any = None


class ChatResponse(BaseModel):
    conversation_id: str
    message_id: str
    reply: str
    language: str = "auto"
    model: str
    tool_events: List[ToolEvent] = Field(default_factory=list)
    pending_approvals: List[Dict[str, Any]] = Field(default_factory=list)
    citations: List[Dict[str, str]] = Field(default_factory=list)


class MemoryCreate(BaseModel):
    category: Literal["preference", "language", "project", "task", "note"] = "note"
    key: str = Field(..., min_length=1, max_length=160)
    value: str = Field(..., min_length=1, max_length=4000)
    source: Literal["user", "agent"] = "user"


class MemoryUpdate(BaseModel):
    category: Optional[Literal["preference", "language", "project", "task", "note"]] = None
    key: Optional[str] = Field(default=None, min_length=1, max_length=160)
    value: Optional[str] = Field(default=None, min_length=1, max_length=4000)


class MemoryOut(BaseModel):
    id: str
    category: str
    key: str
    value: str
    source: str
    created_at: datetime
    updated_at: datetime


class PairingCodeCreate(BaseModel):
    label: str = "New Device"
    expected_device_type: Optional[Literal["android", "windows", "chrome", "web"]] = None
    server_url: Optional[str] = None


class PairingCodeOut(BaseModel):
    code: str
    expires_at: datetime
    server_url: str
    qr_payload: str
    qr_png_base64: Optional[str] = None


class PairingRedeemRequest(BaseModel):
    code: str = Field(..., min_length=4, max_length=16)
    device_name: str = Field(..., min_length=1, max_length=120)
    device_type: Literal["android", "windows", "chrome", "web"]
    capabilities: List[str] = Field(default_factory=list)


class PairingRedeemResponse(BaseModel):
    device_id: str
    device_name: str
    device_type: str
    device_token: str
    ws_url: str


class DeviceOut(BaseModel):
    id: str
    name: str
    device_type: str
    capabilities: List[str] = Field(default_factory=list)
    status: Dict[str, Any] = Field(default_factory=dict)
    online: bool
    is_revoked: bool
    last_seen_at: Optional[datetime] = None


class DeviceActionRequest(BaseModel):
    target_device: Literal["windows", "chrome", "android"]
    action: str = Field(..., min_length=1, max_length=120)
    params: Dict[str, Any] = Field(default_factory=dict)
    require_approval: bool = False
    reason: Optional[str] = None


class ApprovalDecision(BaseModel):
    approved: bool
    note: Optional[str] = None


class ConversationOut(BaseModel):
    id: str
    title: str
    language: str
    updated_at: datetime
    message_count: int = 0


class MessageOut(BaseModel):
    id: str
    conversation_id: str
    role: str
    content: str
    language: str
    device_id: Optional[str] = None
    metadata: Dict[str, Any] = Field(default_factory=dict)
    created_at: datetime


class TaskOut(BaseModel):
    id: str
    conversation_id: Optional[str] = None
    target_device: str
    action: str
    params: Dict[str, Any] = Field(default_factory=dict)
    status: str
    result: Dict[str, Any] = Field(default_factory=dict)
    error_message: Optional[str] = None
    created_at: datetime
    updated_at: datetime


class SearchRequest(BaseModel):
    query: str = Field(..., min_length=1, max_length=500)
    max_results: int = Field(default=5, ge=1, le=10)
