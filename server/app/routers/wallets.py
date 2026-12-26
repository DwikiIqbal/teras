"""Own wallets the Catat form can pick (bank, e-wallet, cash)."""
from fastapi import APIRouter, Depends
from pydantic import BaseModel
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.auth import require_token
from app.db import get_session
from app.models import Wallet
from app.routers.entries import PICKABLE

router = APIRouter(prefix="/v1", dependencies=[Depends(require_token)])


class WalletOut(BaseModel):
    id: int
    name: str
    kind: str


@router.get("/wallets", response_model=list[WalletOut])
def list_wallets(session: Session = Depends(get_session)):
    rows = session.scalars(select(Wallet).where(Wallet.kind.in_(PICKABLE)).order_by(Wallet.name))
    return [WalletOut(id=w.id, name=w.name, kind=w.kind) for w in rows]
