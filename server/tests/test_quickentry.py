import pytest

from app.quickentry import parse_quick_entry


@pytest.mark.parametrize("text,amount,direction,hint", [
    ("makan 15rb", 15000, "out", "Makan"),
    ("makan 15 rb", 15000, "out", "Makan"),
    ("jajan 15 ribu", 15000, "out", "Makan"),
    ("kopi 15k", 15000, "out", "Makan"),
    ("parkir 15000", 15000, "out", "Transport"),
    ("fotokopi 15.000", 15000, "out", "Kuliah"),
    ("bensin 1,5jt", 1500000, "out", "Transport"),
    ("servis 1.5jt", 1500000, "out", None),
    ("tabungan 2jt", 2000000, "out", None),
    ("2 juta laptop", 2000000, "out", None),
    ("+ jual stiker 50k", 50000, "in", None),
])
def test_amount_forms(text, amount, direction, hint):
    q = parse_quick_entry(text)
    assert (q.amount_idr, q.direction, q.category_hint) == (amount, direction, hint)


def test_note_is_the_rest_of_the_text():
    assert parse_quick_entry("makan siang 15rb").note == "makan siang"
    assert parse_quick_entry("+ jual stiker 50k").note == "jual stiker"


def test_no_amount_is_none():
    assert parse_quick_entry("makan siang") is None
