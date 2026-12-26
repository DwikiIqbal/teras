import datetime as dt

from fastapi import APIRouter, Depends, HTTPException, status
from pydantic import BaseModel
from sqlalchemy.orm import Session

from app.assets import NoWallet, UnknownAsset, live_assets, set_balance
from app.auth import require_token
from app.db import get_session

router = APIRouter(prefix="/v1", dependencies=[Depends(require_token)])


class AssetItem(BaseModel):
    name: str
    group: str
    wallet: str | None
    balance_idr: int
    change_today_idr: int
    needs_opening: bool


class AssetsOut(BaseModel):
    total_idr: int
    change_today_idr: int
    as_of: dt.datetime | None
    items: list[AssetItem]


class BalanceIn(BaseModel):
    balance_idr: int


def _now() -> dt.datetime:
    return dt.datetime.now(dt.timezone.utc)


@router.get("/assets", response_model=AssetsOut)
def list_assets(session: Session = Depends(get_session)) -> AssetsOut:
    """Money Manager balances moved by every transaction since the import."""
    return AssetsOut(**live_assets(session, _now()))


@router.put("/assets/{name}/balance", response_model=AssetItem)
def put_balance(name: str, body: BalanceIn, session: Session = Depends(get_session)) -> AssetItem:
    try:
        item = set_balance(session, name, body.balance_idr, _now())
    except UnknownAsset:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Aset tidak ditemukan")
    except NoWallet:
        raise HTTPException(status.HTTP_409_CONFLICT, "Aset ini tidak terhubung ke dompet")
    session.commit()
    return AssetItem(**item)
