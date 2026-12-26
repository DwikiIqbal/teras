"""Fernet encryption for task-source secrets (Moodle tokens, iCal URLs). Key: PP_SECRET_KEY."""
from cryptography.fernet import Fernet

from app.config import Settings, get_settings


def _fernet(settings: Settings | None) -> Fernet:
    key = (settings or get_settings()).secret_key
    if not key:
        raise RuntimeError("PP_SECRET_KEY belum diatur")
    return Fernet(key.encode())


def encrypt_secret(plain: str, settings: Settings | None = None) -> str:
    return _fernet(settings).encrypt(plain.encode()).decode()


def decrypt_secret(token: str, settings: Settings | None = None) -> str:
    return _fernet(settings).decrypt(token.encode()).decode()
