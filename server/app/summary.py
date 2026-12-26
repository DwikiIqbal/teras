"""Money summary for Ringkasan/Duit (spec §8, §16). Dates are bucketed in the owner's timezone."""
import calendar
from datetime import date, datetime, time, timedelta, timezone
from typing import Literal
from zoneinfo import ZoneInfo

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from app.models import AppSetting, Category, RawEmail, RawNotification, Transaction

Period = Literal["week", "month", "year"]
WEEKDAYS = ["Sen", "Sel", "Rab", "Kam", "Jum", "Sab", "Min"]
SHORT_MONTHS = ["Jan", "Feb", "Mar", "Apr", "Mei", "Jun", "Jul", "Agu", "Sep", "Okt", "Nov", "Des"]


def _utc_bounds(start: date, end: date, tz: ZoneInfo) -> tuple[datetime, datetime]:
    """[start 00:00, end+1 00:00) in tz, as UTC."""
    lo = datetime.combine(start, time(0), tz).astimezone(timezone.utc)
    hi = datetime.combine(end + timedelta(days=1), time(0), tz).astimezone(timezone.utc)
    return lo, hi


def _sum(session: Session, kind: str, start: date, end: date, tz: ZoneInfo) -> int:
    lo, hi = _utc_bounds(start, end, tz)
    v = session.scalar(select(func.coalesce(func.sum(Transaction.amount_idr), 0)).where(
        Transaction.kind == kind, Transaction.occurred_at >= lo, Transaction.occurred_at < hi))
    return int(v or 0)


def _spent(session: Session, start: date, end: date, tz: ZoneInfo) -> int:
    return _sum(session, "spending", start, end, tz)


def _shift_month(d: date, months: int) -> date:
    y, m = divmod(d.month - 1 + months, 12)
    return date(d.year + y, m + 1, 1)


def _ranges(period: Period, on: date) -> tuple[date, date, date, date]:
    if period == "year":
        start = date(on.year, 1, 1)
        prev_start = date(on.year - 1, 1, 1)
        prev_len = calendar.monthrange(on.year - 1, on.month)[1]
        prev_end = date(on.year - 1, on.month, min(on.day, prev_len))
        return start, on, prev_start, prev_end
    if period == "month":
        start = on.replace(day=1)
        prev_start = _shift_month(start, -1)
        prev_len = calendar.monthrange(prev_start.year, prev_start.month)[1]
        prev_end = prev_start.replace(day=min(on.day, prev_len))  # 31 Mar → whole February
        return start, on, prev_start, prev_end
    start = on - timedelta(days=on.weekday())
    return start, on, start - timedelta(days=7), on - timedelta(days=7)


def _pct(part: int, whole: int) -> float:
    return round(part * 100 / whole, 1) if whole else 0.0


def _categories(session: Session, start: date, end: date, tz: ZoneInfo, spent: int,
                kind: str = "spending") -> list[dict]:
    lo, hi = _utc_bounds(start, end, tz)
    rows = session.execute(
        select(Category.name, Category.colour_token, func.sum(Transaction.amount_idr))
        .select_from(Transaction).outerjoin(Category, Category.id == Transaction.category_id)
        .where(Transaction.kind == kind, Transaction.occurred_at >= lo, Transaction.occurred_at < hi)
        .group_by(Category.name, Category.colour_token)
    ).all()
    merged: dict[str, dict] = {}
    for name, colour, amount in rows:
        key = name or ("Pemasukan lain" if kind == "income" else "Lainnya")
        item = merged.setdefault(key, {"name": key, "amount": 0, "share": 0.0, "colour_token": colour or "gray/charcoal"})
        item["amount"] += int(amount)
    out = sorted(merged.values(), key=lambda c: c["amount"], reverse=True)
    for c in out:
        c["share"] = _pct(c["amount"], spent)
    return out


def _arc(categories: list[dict], spent: int) -> list[dict]:
    top = [c for c in categories if c["name"] != "Lainnya"][:3]
    rest = spent - sum(c["amount"] for c in top)
    arc = [{"name": c["name"], "share": c["share"]} for c in top]
    if rest > 0:
        arc.append({"name": "Lainnya", "share": _pct(rest, spent)})
    return arc


def _bucket(session: Session, label: str, start: date, end: date, on: date, prev: tuple[date, date] | None,
            tz: ZoneInfo) -> dict:
    """One chart bar: spending and income so far (up to `on`) and in the same slot of the previous period."""
    upto = min(end, on)
    cur = (lambda k: _sum(session, k, start, upto, tz)) if start <= on else (lambda k: 0)
    old = (lambda k: _sum(session, k, prev[0], prev[1], tz)) if prev else (lambda k: 0)
    return {"label": label, "start": start.isoformat(), "end": end.isoformat(),
            "current": cur("spending"), "previous": old("spending"),
            "income": cur("income"), "previous_income": old("income")}


def _month_weeks(session: Session, on: date, tz: ZoneInfo) -> list[dict]:
    first = on.replace(day=1)
    days = calendar.monthrange(on.year, on.month)[1]
    prev_first = _shift_month(first, -1)
    prev_days = calendar.monthrange(prev_first.year, prev_first.month)[1]
    weeks = []
    for i, lo_day in enumerate(range(1, days + 1, 7)):
        hi_day = days if lo_day == 29 else min(lo_day + 6, days)
        prev = ((prev_first.replace(day=lo_day), prev_first.replace(day=min(hi_day, prev_days)))
                if lo_day <= prev_days else None)
        weeks.append(_bucket(session, f"Mg {i + 1}", first.replace(day=lo_day), first.replace(day=hi_day), on, prev, tz))
    return weeks


def _week_days(session: Session, start: date, on: date, tz: ZoneInfo) -> list[dict]:
    out = []
    for i in range(7):
        d = start + timedelta(days=i)
        prev = d - timedelta(days=7)
        out.append(_bucket(session, WEEKDAYS[i], d, d, on, (prev, prev), tz))
    return out


def _year_months(session: Session, on: date, tz: ZoneInfo) -> list[dict]:
    out = []
    for m in range(1, 13):
        m_start = date(on.year, m, 1)
        m_end = date(on.year, m, calendar.monthrange(on.year, m)[1])
        p_start = date(on.year - 1, m, 1)
        p_end = date(on.year - 1, m, calendar.monthrange(on.year - 1, m)[1])
        out.append(_bucket(session, SHORT_MONTHS[m - 1], m_start, m_end, on, (p_start, p_end), tz))
    return out


def _daily(session: Session, start: date, end: date, tz: ZoneInfo) -> list[dict]:
    return [{"date": (start + timedelta(days=i)).isoformat(),
             "spent": _spent(session, start + timedelta(days=i), start + timedelta(days=i), tz)}
            for i in range((end - start).days + 1)]


def _budget(session: Session, period: Period, on: date, spent: int) -> dict:
    """Monthly/weekly/yearly budget (spec 2026-12-12 §7): pace = % used minus % of the period gone."""
    days_in_month = calendar.monthrange(on.year, on.month)[1]
    row = session.get(AppSetting, 1)
    monthly = row.budget_monthly_idr if row is not None else None
    if period == "year":
        days_in_year = 366 if calendar.isleap(on.year) else 365
        amount = monthly * 12 if monthly else None
        elapsed = round(on.timetuple().tm_yday * 100 / days_in_year, 1)
    elif period == "month":
        amount, elapsed = monthly, round(on.day * 100 / days_in_month, 1)
    else:
        amount = round(monthly * 7 / days_in_month) if monthly else None
        elapsed = round(on.isoweekday() * 100 / 7, 1)
    if not amount:
        return {"amount": None, "used_pct": None, "elapsed_pct": elapsed, "pace": None}
    used = round(spent * 100 / amount, 1)
    d = used - elapsed
    pace = "aman" if d <= 0 else "agak_ngebut" if d <= 15 else "kebablasan"
    return {"amount": amount, "used_pct": used, "elapsed_pct": elapsed, "pace": pace}


def compute_summary(session: Session, period: Period, on: date, tz: str = "Asia/Jakarta") -> dict:
    zone = ZoneInfo(tz)
    start, end, prev_start, prev_end = _ranges(period, on)
    spent = _spent(session, start, end, zone)
    prev_spent = _spent(session, prev_start, prev_end, zone)
    categories = _categories(session, start, end, zone, spent)
    income = _sum(session, "income", start, end, zone)
    prev_income = _sum(session, "income", prev_start, prev_end, zone)
    income_categories = _categories(session, start, end, zone, income, kind="income")
    monday = on - timedelta(days=on.weekday())
    month_start = on.replace(day=1)
    prev_month = _shift_month(month_start, -1)
    if period == "year":
        buckets = _year_months(session, on, zone)
    elif period == "month":
        buckets = _month_weeks(session, on, zone)
    else:
        buckets = _week_days(session, monday, on, zone)
    return {
        "budget": _budget(session, period, on, spent),
        "days": _daily(session, month_start, on, zone),
        "previous_days": _daily(session, prev_month, month_start - timedelta(days=1), zone),
        "period": period,
        "range": {"start": start.isoformat(), "end": end.isoformat()},
        "spent": spent,
        "income": income,
        "net": income - spent,
        "income_change_pct": round((income - prev_income) * 100 / prev_income, 1) if prev_income else None,
        "income_categories": income_categories,
        "income_arc": _arc(income_categories, income),
        "spent_this_week": _spent(session, monday, on, zone),
        "spent_today": _spent(session, on, on, zone),
        "previous": {"start": prev_start.isoformat(), "end": prev_end.isoformat(), "spent": prev_spent,
                     "income": prev_income},
        "change_pct": round((spent - prev_spent) * 100 / prev_spent, 1) if prev_spent else None,
        "categories": categories,
        "arc": _arc(categories, spent),
        "weeks": buckets,
        "needs_review": int(session.scalar(
            select(func.count()).select_from(RawNotification).where(RawNotification.status == "needs_review")) or 0)
        + int(session.scalar(
            select(func.count()).select_from(RawEmail).where(RawEmail.status == "needs_review")) or 0),
    }


def period_start(period: Period, d: date) -> date:
    if period == "year":
        return date(d.year, 1, 1)
    return d.replace(day=1) if period == "month" else d - timedelta(days=d.weekday())


def period_end(period: Period, d: date) -> date:
    if period == "year":
        return date(d.year, 12, 31)
    if period == "month":
        return d.replace(day=calendar.monthrange(d.year, d.month)[1])
    return period_start(period, d) + timedelta(days=6)
