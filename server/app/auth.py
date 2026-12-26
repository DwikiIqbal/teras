import hmac

from fastapi import Depends, HTTPException, Request, status

from app.config import Settings


def get_app_settings(request: Request) -> Settings:
    return request.app.state.settings


def check_hermes_bearer(auth_header: str, expected: str | None) -> bool:
    """Verify Authorization: Bearer <hermes_tool_token> in constant time; false if unset."""
    if not expected:
        return False
    scheme, _, token = (auth_header or "").partition(" ")
    return scheme.lower() == "bearer" and hmac.compare_digest(token.encode(), expected.encode())


def require_token(request: Request, settings: Settings = Depends(get_app_settings)) -> None:
    header = request.headers.get("Authorization", "")
    scheme, _, token = header.partition(" ")
    expected = settings.api_token.encode()
    if scheme.lower() != "bearer" or not hmac.compare_digest(token.encode(), expected):
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="unauthorized",
            headers={"WWW-Authenticate": "Bearer"},
        )


def require_hermes_token(request: Request, settings: Settings = Depends(get_app_settings)) -> None:
    if not check_hermes_bearer(request.headers.get("Authorization", ""), settings.hermes_tool_token):
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="unauthorized",
            headers={"WWW-Authenticate": "Bearer"},
        )
