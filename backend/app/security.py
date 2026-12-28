"""Security utilities: pairing codes, hashed device tokens, optional encryption, and memory sanitizer."""
import base64
import hashlib
import hmac
import re
import secrets
from typing import Tuple
from cryptography.fernet import Fernet, InvalidToken


def generate_pairing_code() -> str:
    """Return a human-friendly 8-character uppercase pairing code like ABCD-1234."""
    alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    chars = "".join(secrets.choice(alphabet) for _ in range(8))
    return f"{chars[:4]}-{chars[4:]}"


def generate_device_token() -> str:
    """Generate a high-entropy device bearer token."""
    return f"muse_{secrets.token_urlsafe(32)}"


def hash_token(raw_token: str) -> str:
    """Store only SHA-256 hashes of device tokens in SQLite."""
    return hashlib.sha256(raw_token.encode("utf-8")).hexdigest()


def verify_token_hash(raw_token: str, expected_hash: str) -> bool:
    actual = hash_token(raw_token)
    return hmac.compare_digest(actual, expected_hash)


def derive_fernet(secret_key: str) -> Fernet:
    """Derive a deterministic 32-byte Fernet key from MUSE_SECRET_KEY."""
    digest = hashlib.sha256(secret_key.encode("utf-8")).digest()
    return Fernet(base64.urlsafe_b64encode(digest))


def encrypt_payload(plaintext: str, secret_key: str) -> str:
    if not secret_key:
        return plaintext
    return derive_fernet(secret_key).encrypt(plaintext.encode("utf-8")).decode("utf-8")


def decrypt_payload(ciphertext: str, secret_key: str) -> str:
    if not secret_key:
        return ciphertext
    try:
        return derive_fernet(secret_key).decrypt(ciphertext.encode("utf-8")).decode("utf-8")
    except InvalidToken:
        raise ValueError("Invalid encrypted payload or mismatched MUSE_SECRET_KEY")


# Patterns for sensitive secrets that MUST NEVER be stored in personal memory
_SENSITIVE_PATTERNS = [
    (re.compile(r"\bAIza[0-9A-Za-z\-_]{25,}\b"), "Google API key"),
    (re.compile(r"\bgh[pousr]_[0-9A-Za-z]{25,}\b"), "GitHub token"),
    (re.compile(r"\bsk-[0-9A-Za-z\-_]{20,}\b"), "API secret key"),
    (re.compile(r"\bmuse_[0-9A-Za-z\-_]{25,}\b"), "MUSE device token"),
    (re.compile(r"(?i)\b(password|passwd|pwd|otp|cvv|pin\s+code|api[_\s]?key|secret[_\s]?key|private[_\s]?key)\s*[:=]\s*\S+"), "credential or secret"),
    (re.compile(r"\b(?:\d[ -]*?){13,19}\b"), "possible payment card number"),
    (re.compile(r"-----BEGIN [A-Z ]*PRIVATE KEY-----"), "private key block"),
]


def detect_sensitive_content(text: str) -> Tuple[bool, str]:
    """Check whether text looks like a password, API key, OTP, card number, or secret."""
    if not text:
        return False, ""
    for pattern, reason in _SENSITIVE_PATTERNS:
        if pattern.search(text):
            return True, reason
    return False, ""
