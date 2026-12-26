from collections.abc import Callable

from app.parsers import brimo, dana, gopay, investment, jago, jakone, shopeepay
from app.parsers.common import IGNORE_PATTERNS, IGNORED, NEEDS_REVIEW, PROMO_PATTERNS, ParseResult

__all__ = ["ParseResult", "parse_notification", "PARSERS"]

PARSERS: dict[str, Callable[[str, str], ParseResult | None]] = {
    "id.co.bri.brimo": brimo.parse,
    "id.dana": dana.parse,
    "com.shopee.id": shopeepay.parse,
    "com.shopeepay.id": shopeepay.parse,
    "com.jago.digitalBanking": jago.parse,
    "com.gojek.gopay": gopay.parse,
    "com.dev.jakone.mbanking": jakone.parse,
    "com.bibit.bibitid": investment.parse,
    "com.stockbit.android": investment.parse,
    "com.EmasDigi": investment.parse,
}


def parse_notification(package: str, title: str, text: str, big_text: str | None) -> ParseResult:
    body = big_text or text or ""
    full = f"{title or ''} {body}"
    if IGNORE_PATTERNS.search(full):
        return IGNORED
    parser = PARSERS.get(package)
    if parser is None:
        return IGNORED  # not a wallet we read money from (e.g. investment app ads)
    result = parser(title or "", body)
    if result is not None:
        return result
    if PROMO_PATTERNS.search(full):
        return IGNORED
    return NEEDS_REVIEW
