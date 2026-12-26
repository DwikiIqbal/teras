import datetime as dt

from fastapi import APIRouter, Depends
from pydantic import BaseModel
from sqlalchemy import func, select
from sqlalchemy.orm import Session

from app.auth import require_token
from app.db import get_session
from app.models import BibitSnapshot, ReptileEntry, Transaction

router = APIRouter(prefix="/v1", dependencies=[Depends(require_token)])

MOVEMENTS_SHOWN = 50


class Movement(BaseModel):
    id: int
    occurred_at: dt.datetime
    investment_type: str | None
    amount_idr: int
    counterparty: str | None


def _tx_sum(session: Session, itype: str) -> int:
    return int(session.scalar(select(func.coalesce(func.sum(Transaction.amount_idr), 0)).where(
        Transaction.kind == "investment", Transaction.investment_type == itype)) or 0)


def _entry_sum(session: Session, etype: str) -> int:
    return int(session.scalar(select(func.coalesce(func.sum(ReptileEntry.amount_idr), 0))
                              .where(ReptileEntry.type == etype)) or 0)


@router.get("/investments")
def get_investments(session: Session = Depends(get_session)):
    snap = session.scalar(select(BibitSnapshot).order_by(BibitSnapshot.date.desc(), BibitSnapshot.id.desc()).limit(1))
    stock = session.scalar(select(ReptileEntry).where(ReptileEntry.type == "stock_value")
                           .order_by(ReptileEntry.date.desc(), ReptileEntry.id.desc()).limit(1))
    moves = session.scalars(select(Transaction).where(Transaction.kind == "investment")
                            .order_by(Transaction.occurred_at.desc(), Transaction.id.desc()).limit(MOVEMENTS_SHOWN))
    return {
        "bibit": {"balance_idr": snap.balance_idr if snap else None,
                  "as_of": snap.date.isoformat() if snap else None,
                  "net_in": _tx_sum(session, "bibit_in") - _tx_sum(session, "bibit_out")},
        "reptile": {"capital_in": _tx_sum(session, "reptile_capital") + _entry_sum(session, "cash_capital"),
                    "profit_received": _tx_sum(session, "reptile_profit") + _entry_sum(session, "cash_profit"),
                    "stock_value": stock.amount_idr if stock else None,
                    "stock_as_of": stock.date.isoformat() if stock else None},
        "stockbit": {"net_in": _tx_sum(session, "stockbit_in") - _tx_sum(session, "stockbit_out")},
        "emas": {"net_in": _tx_sum(session, "emas_in") - _tx_sum(session, "emas_out")},
        "movements": [Movement(id=t.id, occurred_at=t.occurred_at, investment_type=t.investment_type,
                               amount_idr=t.amount_idr, counterparty=t.counterparty).model_dump(mode="json")
                      for t in moves],
    }
