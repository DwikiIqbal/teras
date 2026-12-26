package id.dwiki.pusatpribadi.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Response from `POST /v1/receipts/parse` (never persists a transaction). */
@Serializable
data class ReceiptParseOut(
    @SerialName("is_receipt") val isReceipt: Boolean,
    val confidence: String = "low",
    val wallet: String? = null,
    val direction: String = "out",
    val kind: String = "spending",
    @SerialName("target_wallet") val targetWallet: String? = null,
    @SerialName("amount_idr") val amountIdr: Long? = null,
    val counterparty: String? = null,
    @SerialName("occurred_at") val occurredAt: String? = null,
    @SerialName("suggested_category") val suggestedCategory: String? = null,
)

/** Payload for `POST /v1/entries/receipt` when the user taps Simpan on the confirmation card. */
@Serializable
data class ReceiptSaveIn(
    val wallet: String,
    val direction: String = "out",
    val kind: String = "spending",
    @SerialName("target_wallet") val targetWallet: String? = null,
    @SerialName("amount_idr") val amountIdr: Long,
    val counterparty: String? = null,
    val category: String? = null,
    @SerialName("occurred_at") val occurredAt: String? = null,
    val note: String? = null,
)

/** Response from `POST /v1/entries/receipt`. */
@Serializable
data class ReceiptSaveOut(
    val id: Long,
    val deduplicated: Boolean,
)
