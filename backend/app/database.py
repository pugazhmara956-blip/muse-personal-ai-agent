"""SQLAlchemy 2.0 database models and session management for MUSE."""
from datetime import datetime, timezone
from typing import Generator
from sqlalchemy import (
    Boolean,
    Column,
    DateTime,
    ForeignKey,
    Integer,
    String,
    Text,
    create_engine,
    event,
)
from sqlalchemy.orm import DeclarativeBase, Session, relationship, sessionmaker

from .config import get_settings


def utcnow() -> datetime:
    return datetime.now(timezone.utc)


class Base(DeclarativeBase):
    pass


class Device(Base):
    __tablename__ = "devices"

    id = Column(String(64), primary_key=True)
    name = Column(String(120), nullable=False)
    device_type = Column(String(32), nullable=False)  # android | windows | chrome | web
    token_hash = Column(String(128), nullable=False, unique=True, index=True)
    capabilities_json = Column(Text, default="[]")
    status_json = Column(Text, default="{}")
    is_revoked = Column(Boolean, default=False, nullable=False)
    last_seen_at = Column(DateTime(timezone=True), default=utcnow)
    created_at = Column(DateTime(timezone=True), default=utcnow)


class PairingCode(Base):
    __tablename__ = "pairing_codes"

    code = Column(String(16), primary_key=True)
    created_by_device_id = Column(String(64), nullable=True)
    expected_device_type = Column(String(32), nullable=True)
    label = Column(String(120), default="New Device")
    is_used = Column(Boolean, default=False, nullable=False)
    expires_at = Column(DateTime(timezone=True), nullable=False)
    created_at = Column(DateTime(timezone=True), default=utcnow)


class Conversation(Base):
    __tablename__ = "conversations"

    id = Column(String(64), primary_key=True)
    title = Column(String(200), default="New Conversation", nullable=False)
    language = Column(String(16), default="auto")  # auto | en | ta
    last_interaction_id = Column(String(200), nullable=True)
    created_at = Column(DateTime(timezone=True), default=utcnow)
    updated_at = Column(DateTime(timezone=True), default=utcnow, onupdate=utcnow)

    messages = relationship(
        "Message",
        back_populates="conversation",
        cascade="all, delete-orphan",
        order_by="Message.created_at",
    )


class Message(Base):
    __tablename__ = "messages"

    id = Column(String(64), primary_key=True)
    conversation_id = Column(String(64), ForeignKey("conversations.id", ondelete="CASCADE"), index=True, nullable=False)
    role = Column(String(20), nullable=False)  # user | assistant | tool | system
    content = Column(Text, nullable=False)
    language = Column(String(16), default="en")
    device_id = Column(String(64), nullable=True)
    metadata_json = Column(Text, default="{}")
    created_at = Column(DateTime(timezone=True), default=utcnow)

    conversation = relationship("Conversation", back_populates="messages")


class Memory(Base):
    __tablename__ = "memories"

    id = Column(String(64), primary_key=True)
    category = Column(String(40), default="note", index=True)  # preference | language | project | task | note
    key = Column(String(160), nullable=False)
    value = Column(Text, nullable=False)
    source = Column(String(40), default="user")  # user | agent
    created_at = Column(DateTime(timezone=True), default=utcnow)
    updated_at = Column(DateTime(timezone=True), default=utcnow, onupdate=utcnow)


class TaskRecord(Base):
    __tablename__ = "tasks"

    id = Column(String(64), primary_key=True)
    conversation_id = Column(String(64), nullable=True, index=True)
    target_device = Column(String(32), nullable=False)  # backend | android | windows | chrome
    action = Column(String(120), nullable=False)
    params_json = Column(Text, default="{}")
    status = Column(String(32), default="pending", index=True)  # pending | awaiting_approval | running | completed | failed | rejected
    result_json = Column(Text, default="{}")
    error_message = Column(Text, nullable=True)
    created_at = Column(DateTime(timezone=True), default=utcnow)
    updated_at = Column(DateTime(timezone=True), default=utcnow, onupdate=utcnow)


class ApprovalRequest(Base):
    __tablename__ = "approvals"

    id = Column(String(64), primary_key=True)
    task_id = Column(String(64), ForeignKey("tasks.id", ondelete="CASCADE"), nullable=True)
    target_device = Column(String(32), nullable=False)
    action = Column(String(120), nullable=False)
    reason = Column(Text, nullable=False)
    risk_level = Column(String(20), default="high")  # medium | high | critical
    details_json = Column(Text, default="{}")
    status = Column(String(20), default="pending", index=True)  # pending | approved | rejected | expired
    created_at = Column(DateTime(timezone=True), default=utcnow)
    resolved_at = Column(DateTime(timezone=True), nullable=True)


class FileTransfer(Base):
    __tablename__ = "file_transfers"

    id = Column(String(64), primary_key=True)
    sender_device_id = Column(String(64), nullable=True)
    target_device_id = Column(String(64), nullable=True)
    filename = Column(String(255), nullable=False)
    mime_type = Column(String(120), default="application/octet-stream")
    size_bytes = Column(Integer, default=0)
    status = Column(String(32), default="awaiting_approval")  # awaiting_approval | approved | completed | rejected
    storage_path = Column(Text, nullable=True)
    created_at = Column(DateTime(timezone=True), default=utcnow)


_engine = None
_SessionLocal = None


def init_engine(database_url: str | None = None):
    global _engine, _SessionLocal
    url = database_url or get_settings().muse_database_url
    connect_args = {"check_same_thread": False} if url.startswith("sqlite") else {}
    _engine = create_engine(url, connect_args=connect_args, future=True)

    if url.startswith("sqlite"):
        @event.listens_for(_engine, "connect")
        def set_sqlite_pragma(dbapi_connection, _connection_record):
            cursor = dbapi_connection.cursor()
            cursor.execute("PRAGMA foreign_keys=ON")
            cursor.execute("PRAGMA journal_mode=WAL")
            cursor.close()

    _SessionLocal = sessionmaker(bind=_engine, autoflush=False, autocommit=False, expire_on_commit=False)
    Base.metadata.create_all(bind=_engine)
    return _engine


def get_session_factory():
    global _SessionLocal
    if _SessionLocal is None:
        init_engine()
    return _SessionLocal


def get_db() -> Generator[Session, None, None]:
    factory = get_session_factory()
    db = factory()
    try:
        yield db
    finally:
        db.close()
