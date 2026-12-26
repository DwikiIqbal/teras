from fastapi import APIRouter, Depends

from app import __version__
from app.auth import require_token

router = APIRouter(prefix="/v1", dependencies=[Depends(require_token)])


@router.get("/health")
def health() -> dict:
    return {"status": "ok", "version": __version__}
