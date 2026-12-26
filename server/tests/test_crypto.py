import pytest
from cryptography.fernet import Fernet

from app.config import Settings
from app.crypto import decrypt_secret, encrypt_secret


@pytest.fixture
def keyed():
    return Settings(api_token="t", secret_key=Fernet.generate_key().decode())


def test_round_trip(keyed):
    token = encrypt_secret("abc123token", keyed)
    assert token != "abc123token"
    assert "abc123token" not in token
    assert decrypt_secret(token, keyed) == "abc123token"


def test_missing_key_raises():
    s = Settings(api_token="t", secret_key=None)
    with pytest.raises(RuntimeError, match="PP_SECRET_KEY belum diatur"):
        encrypt_secret("x", s)
    with pytest.raises(RuntimeError, match="PP_SECRET_KEY belum diatur"):
        decrypt_secret("x", s)
