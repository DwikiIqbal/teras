# Notification fixtures

`notifications/<wallet>.jsonl` holds one labelled synthetic notification per line:

```json
{"raw": {"package": "...", "title": "...", "text": "...", "big_text": null, "posted_at": "..."},
 "expect": {"status": "parsed|ignored", "direction": "out|in|null", "amount_idr": 0, "counterparty": "..."}}
```

All entries in this public repository use anonymized/synthetic names and placeholder account numbers.
Never commit real bank account numbers, OTPs, or personal counterparty names to git.
