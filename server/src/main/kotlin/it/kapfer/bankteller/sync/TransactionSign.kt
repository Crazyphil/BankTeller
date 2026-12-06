package it.kapfer.bankteller.sync

/**
 * Sign/indicator reconciliation for Enable Banking transactions — design D8.
 *
 * ## Observed convention (pinned empirically)
 *
 * Enable Banking emits `transaction_amount.amount` as an **unsigned magnitude**;
 * the direction lives on `credit_debit_indicator` (`CRDT` = money in,
 * `DBIT` = money out). This was verified against Enable Banking's own published
 * sample transaction data (611 connector-output transactions: zero amount
 * strings carry a sign, all `DBIT` amounts are positive) and is stated
 * explicitly in Enable Banking's transaction-sync guide ("the monetary value of
 * the transaction, represented as an absolute value without a sign").
 * Corroborated by a real third-party response using EB's raw NextGenPSD2 shape
 * (`DBIT` with `"amount": "25.50"`).
 *
 * ## Policy
 *
 * The display/stored sign is derived from the indicator (`CRDT` → `+`,
 * `DBIT` → `-`). The amount string's own sign is only a cross-check: when it
 * contradicts the indicator, the indicator still wins and
 * [Reconciliation.mismatch] is set so the persistence layer can log the
 * anomaly. When the indicator is missing/unknown, the mapper falls back to the
 * amount string's own sign and never invents one.
 *
 * The client (`EnableBankingClient`) keeps both wire fields verbatim; this
 * object is the single place where they are reconciled. It is deliberately
 * tiny and free of I/O so both the persistence and serving layers can share it.
 */
object TransactionSign {

    /** Credit (money in) indicator value. */
    const val CREDIT = "CRDT"

    /** Debit (money out) indicator value. */
    const val DEBIT = "DBIT"

    /**
     * Result of reconciling one transaction amount with its direction indicator.
     *
     * @property indicator the raw `credit_debit_indicator`, preserved verbatim.
     * @property amountString the raw `transaction_amount.amount`, preserved verbatim.
     * @property sign the indicator-derived sign (`+`/`-`); null only when neither
     *   the indicator nor the amount string carries any sign information.
     * @property magnitude the amount string with any leading sign removed.
     * @property displayAmount [sign] followed by [magnitude] — the signed amount the
     *   persistence/serving layers use (equals [amountString] when no sign can be
     *   derived, and empty when the amount is blank).
     * @property mismatch true when the amount string's own sign contradicts the
     *   indicator (e.g. `DBIT` with a `+` prefix). The indicator still wins; this
     *   flag only reports the cross-check result.
     */
    data class Reconciliation(
        val indicator: String?,
        val amountString: String?,
        val sign: Char?,
        val magnitude: String,
        val displayAmount: String,
        val mismatch: Boolean,
    )

    /**
     * Derives the signed amount from the credit/debit indicator and cross-checks
     * the wire amount string's own sign (design D8).
     *
     * @param amountString the raw `transaction_amount.amount` (nullable for
     *   tolerant parsing; a null/blank value yields an empty [Reconciliation.displayAmount]).
     * @param creditDebitIndicator the raw `credit_debit_indicator` (`CRDT`/`DBIT`;
     *   any other value — including null — falls back to the amount string's sign).
     */
    fun reconcile(amountString: String?, creditDebitIndicator: String?): Reconciliation {
        val raw = amountString ?: ""
        val indicatorSign = when (creditDebitIndicator) {
            CREDIT -> '+'
            DEBIT -> '-'
            else -> null
        }
        val stringSign = when {
            raw.startsWith("-") -> '-'
            raw.startsWith("+") -> '+'
            else -> null
        }
        val sign = indicatorSign ?: stringSign
        val magnitude = if (stringSign != null) raw.substring(1) else raw
        val displayAmount = when {
            sign == null || magnitude.isEmpty() -> raw
            else -> "$sign$magnitude"
        }
        return Reconciliation(
            indicator = creditDebitIndicator,
            amountString = amountString,
            sign = sign,
            magnitude = magnitude,
            displayAmount = displayAmount,
            mismatch = indicatorSign != null && stringSign != null && indicatorSign != stringSign,
        )
    }

    /** Convenience accessor for the signed amount string only. */
    fun displayAmount(amountString: String?, creditDebitIndicator: String?): String =
        reconcile(amountString, creditDebitIndicator).displayAmount
}
