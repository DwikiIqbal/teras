import pytest

from app.money import parse_amount_idr


@pytest.mark.parametrize("s,v", [("Rp25.000", 25000), ("Rp 25.000,00", 25000), ("IDR 25,000", 25000),
                                 ("Rp1.250.000", 1250000), ("sebesar Rp 500.000 berhasil", 500000),
                                 ("Rp1.000 telah diterima", 1000), ("Rp42.500 dibayar", 42500), ("tanpa angka", None)])
def test_parse_amount(s, v):
    assert parse_amount_idr(s) == v
