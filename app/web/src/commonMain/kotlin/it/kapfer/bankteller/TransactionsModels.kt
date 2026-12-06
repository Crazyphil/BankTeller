package it.kapfer.bankteller

/**
 * A transaction row returned by GET /api/transactions.
 * Mirrors the spec delta in openspec/changes/transaction-sync/specs/transaction-history/spec.md.
 */
data class TransactionItem(
    val id: Long,
    val accountId: Long,
    val accountName: String,
    val bankName: String,
    val bankCountry: String,
    /** Stored status: "BOOK", "PDNG", "SCHD", etc. */
    val status: String,
    val amount: String,
    val currency: String,
    /** "CRDT" for credit (+), "DBIT" for debit (-). */
    val creditDebitIndicator: String? = null,
    val counterpartyName: String? = null,
    /** The counterparty's full (unmasked) IBAN. */
    val counterpartyIban: String? = null,
    val remittanceInformation: List<String> = emptyList(),
    val bookingDate: String? = null,
    val valueDate: String? = null,
    val transactionDate: String? = null,
    val entryReference: String? = null,
    val balanceAfterTransaction: String? = null,
    val isLocalCopy: Boolean = false,
    /**
     * Promotion detail (task 4.3, review B1): present on rows promoted from
     * pending — a permanent row fact (per the amended transaction-history
     * delta, never cleared by later updates). Parsed from the server's
     * `promoted` object `{"from_status": "PDNG", "previous_amount": "…"}` —
     * the previous amount present when it differed.
     */
    val promotion: TransactionPromotion? = null,
)

/**
 * The promotion detail object on a promoted row (task 4.3): from which status
 * the row was promoted and the previous amount when it differed.
 */
data class TransactionPromotion(
    val fromStatus: String? = null,
    val previousAmount: String? = null,
)

/**
 * Envelope returned by GET /api/transactions.
 */
data class TransactionsResponse(
    val transactions: List<TransactionItem>,
    val nextCursor: String?,
    val totalCount: Long,
)
