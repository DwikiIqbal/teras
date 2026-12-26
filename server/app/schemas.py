from typing import Literal

from pydantic import AwareDatetime, BaseModel, Field, field_validator


class RawIn(BaseModel):
    notification_key: str = Field(min_length=1, max_length=512)
    package: str = Field(min_length=1, max_length=255)
    title: str = ""
    text: str = ""
    big_text: str | None = None
    posted_at: AwareDatetime
    user_note: str | None = None


class RawBatchIn(BaseModel):
    items: list[RawIn] = Field(max_length=500)


class RawBatchOut(BaseModel):
    accepted: int
    duplicates: int


class RawCountOut(BaseModel):
    total: int
    by_package: dict[str, int]


class ChoiceIn(BaseModel):
    package: str = Field(min_length=1, max_length=255)
    notification_key: str = Field(min_length=1, max_length=512)
    posted_at: AwareDatetime
    kind: Literal["income", "spending", "transfer"]
    note: str | None = None
    category: str | None = Field(default=None, max_length=64)
    target_wallet: str | None = Field(default=None, max_length=64)
    amount_idr: int | None = Field(default=None, gt=0)


class ChoiceOut(BaseModel):
    raw_id: int
    transaction_id: int | None


class RawNoteIn(BaseModel):
    package: str = Field(min_length=1, max_length=255)
    notification_key: str = Field(min_length=1, max_length=512)
    posted_at: AwareDatetime
    user_note: str = Field(min_length=1)

    @field_validator("user_note")
    @classmethod
    def _require_non_blank_note(cls, value: str) -> str:
        if not value.strip():
            raise ValueError("user_note must not be blank")
        return value


class RawNoteOut(BaseModel):
    updated: bool
    raw_id: int
