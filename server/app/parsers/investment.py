"""Bibit, Stockbit and EmasDigi notifications.

Synthetic wording (no real buy/sell sample captured yet); Plan 2b Task 7 replaces it from real fixtures.
Direction is seen from the investment account: buying puts money in ("in"), selling/cashing out takes it out.
"""
import re

from app.money import parse_amount_idr
from app.parsers.common import IGNORED, ParseResult

_AMT = re.compile(r"Rp\s?[\d.,]+", re.IGNORECASE)
# "Pembelian Reksa Dana Sucorinvest Money Market sebesar Rp100.000 berhasil"
_BUY = re.compile(r"\b(pembelian|beli|top ?up|setor)\b\s*(?P<who>.*?)\s*(?:sebesar|senilai|rp)", re.IGNORECASE)
# "Penjualan saham BBCA senilai Rp50.000 berhasil", "Pencairan dana Rp75.000 sedang diproses"
_SELL = re.compile(r"\b(penjualan|jual|pencairan|tarik)\b\s*(?P<who>.*?)\s*(?:sebesar|senilai|rp)", re.IGNORECASE)


def parse(title: str, body: str) -> ParseResult | None:
    m_amt = _AMT.search(body)
    amount = parse_amount_idr(m_amt.group(0)) if m_amt else None
    if amount is None:
        return IGNORED  # no rupiah amount: market news, dividend teasers in $, trade prompts
    for regex, direction in ((_SELL, "out"), (_BUY, "in")):
        m = regex.search(body)
        if m:
            return ParseResult("parsed", direction, amount, m.group("who").strip() or None)
    return None
