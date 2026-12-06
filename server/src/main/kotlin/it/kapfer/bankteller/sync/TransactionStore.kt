package it.kapfer.bankteller.sync

import it.kapfer.bankteller.database.BankTellerDatabase
import it.kapfer.bankteller.database.Transactions
import it.kapfer.bankteller.enablebanking.BankTransactionCode
import it.kapfer.bankteller.enablebanking.TransactionResource
import java.math.BigDecimal
import java.security.MessageDigest
import java.time.LocalDate
import kotlin.math.abs
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * Persistence for fetched Enable Banking transactions (transaction-sync tasks
 * 2.2 + 2.3; design D3/D4/D8).
 *
 * One entry point, [applyFetchedTransactions], performs the whole per-account
 * reconcile in ONE SQLDelight transaction:
 *
 * 1. **Booked identity (task 2.2)** — a non-`PDNG` entry is matched by the
 *    compound key (account row, whose `identification_hash` is the
 *    document-level first key component, + `entry_reference`). Entries whose
 *    reference is NULL (or whose reference is newly present but the stored row
 *    has none) fall back to the content hash: a SHA-256 over the normalized
 *    signed amount, currency, direction indicator, booking date, counterparty
 *    name and remittance. The lookup is window-scoped by the booking date
 *    inside the hash and collision-tolerant (first unused match by id), so a
 *    re-fetch never duplicates a stable entry — including multiple identical
 *    NULL-reference entries, which are reconciled occurrence-by-occurrence.
 *    NULL-reference entries are stored with `entry_reference` NULL (never an
 *    invented value).
 *
 * 2. **Pending overlay (task 2.3)** — `PDNG` rows are unkeyed. Each fetch
 *    reconciles them against the account's open pending set by a
 *    content-normalized best match (direction/currency gate; reference, booking
 *    date proximity, counterparty, remittance and amount as weighted signals).
 *    A match updates the row in place and resets its absence streak; a new
 *    entry is inserted. An existing pending row **not** seen in this fetch gets
 *    its `pending_absence_streak` incremented and is deleted only when it
 *    reaches 2 — absence across two consecutive successful runs, never a
 *    single missed fetch. A failed fetch never reaches this store, so it can
 *    never count as an absence.
 *
 * 3. **Promotion (task 2.3/design D4)** — before inserting a booked entry, the
 *    account's open pending set is checked for a plausible match. A match is
 *    replaced by the booked row in place and the `PDNG → BOOK` state change is
 *    recorded on the row (`promoted_from_status = 'PDNG'`), with the previous
 *    amount when it differed. A promoted row already carries the historical
 *    first-recording run reference and is never re-counted as absent.
 *
 * `sync_log_id` is the run that FIRST recorded a row: inserts set it, updates
 * never touch it. `content_hash` and the pending columns are written on every
 * mutation; the promotion columns are only written by the promotion path.
 *
 * Sign handling follows [TransactionSign]: the stored `amount` is the signed
 * display amount derived from `credit_debit_indicator` (design D8), and the
 * wire amount's own sign is only a cross-check.
 */
class TransactionStore(private val database: BankTellerDatabase) {

    /**
     * One account's fetch window. Both bounds are ISO-8601 booking dates. When
     * both are present the content-hash fallback is additionally scoped to rows
     * whose booking date falls inside the window (NULL-dated rows stay
     * eligible; their date is already part of the hash).
     */
    data class FetchWindow(val from: String? = null, val to: String? = null) {
        val isBounded: Boolean get() = from != null && to != null
    }

    /** Counters for one [applyFetchedTransactions] call (diagnostics/tests). */
    data class ApplyResult(
        val inserted: Int = 0,
        val updated: Int = 0,
        val promoted: Int = 0,
        val pendingInserted: Int = 0,
        val pendingUpdated: Int = 0,
        val pendingRemoved: Int = 0,
    )

    /**
     * Reconciles one account's fetched entries with storage in a single
     * transaction.
     *
     * @param accountId the owning account row.
     * @param syncLogId the run that first records newly inserted rows; may be
     *   null when the caller cannot provide it (updates never use it).
     * @param resources the fully paginated wire entries for this account.
     * @param window the fetch window (see [FetchWindow]).
     * @param nowMillis the transaction timestamps.
     */
    fun applyFetchedTransactions(
        accountId: Long,
        syncLogId: Long?,
        resources: List<TransactionResource>,
        window: FetchWindow = FetchWindow(),
        nowMillis: Long = System.currentTimeMillis(),
    ): ApplyResult {
        val incoming = resources.map(::normalize)
        // Snapshot the open pending set BEFORE any writes: promoted rows leave
        // the set as the reconcile progresses, and the absence pass must only
        // consider rows that existed at fetch start.
        val openPending = database.transactionsQueries
            .selectPendingByAccountId(accountId)
            .executeAsList()
        val usedKeyedIds = mutableSetOf<Long>()
        val accountedPendingIds = mutableSetOf<Long>()

        var inserted = 0
        var updated = 0
        var promoted = 0
        var pendingInserted = 0
        var pendingUpdated = 0
        var pendingRemoved = 0

        database.transaction {
            // Phase A: reconcile this fetch's pending entries against the
            // account's open pending set (and against each other — an entry
            // inserted earlier in this fetch is not in the pre-fetch snapshot,
            // so identical pending duplicates are all stored, then reconciled
            // occurrence-by-occurrence on the next fetch).
            for (tx in incoming.filter { it.isPending }) {
                val match = bestPendingMatch(openPending, accountedPendingIds, tx)
                if (match != null) {
                    updateFields(match.id, tx, effectiveReference(match, tx), nowMillis)
                    accountedPendingIds.add(match.id)
                    pendingUpdated++
                } else {
                    insert(accountId, tx, syncLogId, nowMillis)
                    pendingInserted++
                }
            }

            // Phase B: the account's open pending set AFTER this fetch's pending
            // writes. Booked arrivals are matched against this set, so a status
            // transition that arrives in the same fetch as the pending entry
            // (or a page-order race) still promotes in place rather than
            // duplicating.
            val currentPending = database.transactionsQueries
                .selectPendingByAccountId(accountId)
                .executeAsList()

            // Phase C: reconcile booked/keyed entries. Pass 1 matches existing
            // keyed rows or a pending row (promotion); the leftovers are
            // collected and inserted in pass 2, so a row inserted by this fetch
            // can never absorb a later legitimate duplicate from the same
            // fetch. The `used` sets make each stored row consumable once.
            val toInsert = mutableListOf<IncomingTx>()
            for (tx in incoming.filter { !it.isPending }) {
                val keyed = findKeyedMatch(accountId, tx, window, usedKeyedIds)
                if (keyed != null) {
                    updateFields(keyed.id, tx, effectiveReference(keyed, tx), nowMillis)
                    usedKeyedIds.add(keyed.id)
                    updated++
                    continue
                }
                val pendingMatch = bestPendingMatch(currentPending, accountedPendingIds, tx)
                if (pendingMatch != null) {
                    val previousAmount = pendingMatch.amount
                    updateFields(
                        id = pendingMatch.id,
                        tx = tx,
                        effectiveReference = effectiveReference(pendingMatch, tx),
                        nowMillis = nowMillis,
                    )
                    usedKeyedIds.add(pendingMatch.id)
                    accountedPendingIds.add(pendingMatch.id)
                    val previous = previousAmount.takeIf { normalizeAmount(it) != normalizeAmount(tx.amount) }
                    database.transactionsQueries.setTransactionPromotion(
                        promoted_from_status = PENDING_STATUS,
                        promoted_previous_amount = previous,
                        updated_at = nowMillis,
                        id = pendingMatch.id,
                    )
                    promoted++
                } else {
                    toInsert.add(tx)
                }
            }
            for (tx in toInsert) {
                insert(accountId, tx, syncLogId, nowMillis)
                inserted++
            }

            // Phase D: absence rule. A pending row that existed at fetch start
            // and was not seen (neither updated nor promoted) is one run absent;
            // two consecutive absences delete it.
            for (row in openPending) {
                if (row.id in accountedPendingIds) continue
                val nextStreak = row.pending_absence_streak + 1
                if (nextStreak >= ABSENCE_DELETE_THRESHOLD) {
                    database.transactionsQueries.deleteTransactionById(row.id)
                    pendingRemoved++
                } else {
                    database.transactionsQueries.incrementPendingAbsence(nowMillis, row.id)
                }
            }
        }

        return ApplyResult(
            inserted = inserted,
            updated = updated,
            promoted = promoted,
            pendingInserted = pendingInserted,
            pendingUpdated = pendingUpdated,
            pendingRemoved = pendingRemoved,
        )
    }

    // ------------------------------------------------------------------
    // Booked identity
    // ------------------------------------------------------------------

    /**
     * Finds the stored keyed (non-pending) row for an incoming booked entry.
     * Stable-reference match first, then the content-hash fallback:
     * - incoming has a reference → the fallback may only adopt a row that has
     *   NO reference (a ref appearing later must not merge two distinct
     *   reference-keyed transactions);
     * - incoming has no reference → any keyed row with the same content is a
     *   candidate, but its stored reference is preserved by
     *   [effectiveReference].
     * Rows already consumed earlier in the same fetch are skipped so
     * legitimate identical duplicates are each reconciled once.
     */
    private fun findKeyedMatch(
        accountId: Long,
        tx: IncomingTx,
        window: FetchWindow,
        used: Set<Long>,
    ): Transactions? {
        val reference = tx.entryReference
        if (reference != null) {
            database.transactionsQueries
                .selectKeyedByEntryReference(accountId, reference)
                .executeAsList()
                .firstOrNull { it.id !in used }
                ?.let { return it }
        }
        val candidates = if (window.isBounded) {
            database.transactionsQueries
                .selectKeyedByContentHashInWindow(accountId, tx.contentHash, window.from, window.to)
                .executeAsList()
        } else {
            database.transactionsQueries
                .selectKeyedByContentHash(accountId, tx.contentHash)
                .executeAsList()
        }
        return candidates.firstOrNull { candidate ->
            candidate.id !in used &&
                (reference == null || candidate.entry_reference == null)
        }
    }

    /** Keeps a stored (stable) reference when the wire entry omits it. */
    private fun effectiveReference(existing: Transactions, tx: IncomingTx): String? =
        tx.entryReference ?: existing.entry_reference

    // ------------------------------------------------------------------
    // Pending overlay + promotion matching
    // ------------------------------------------------------------------

    /**
     * Best pending candidate for an incoming entry (booked arrival or pending
     * update). Direction and currency gate the candidate set; matching is
     * scored on identifying signals so an amount change alone does not prevent
     * an in-place update. Ties keep the earliest row (the snapshot is id ASC).
     */
    private fun bestPendingMatch(
        pending: List<Transactions>,
        accounted: Set<Long>,
        tx: IncomingTx,
    ): Transactions? {
        var best: Transactions? = null
        var bestScore = 0
        for (candidate in pending) {
            if (candidate.id in accounted) continue
            val score = pendingMatchScore(candidate, tx)
            if (score > bestScore) {
                best = candidate
                bestScore = score
            }
        }
        return best
    }

    private fun pendingMatchScore(existing: Transactions, incoming: IncomingTx): Int {
        if (existing.currency.isNotBlank() && incoming.currency.isNotBlank() &&
            !existing.currency.equals(incoming.currency, ignoreCase = true)
        ) {
            return 0
        }
        if (existing.credit_debit_indicator.isNotBlank() && incoming.indicator.isNotBlank() &&
            !existing.credit_debit_indicator.equals(incoming.indicator, ignoreCase = true)
        ) {
            return 0
        }
        var score = 0
        var hasSignal = false
        if (incoming.entryReference != null && existing.entry_reference == incoming.entryReference) {
            score += 1_000
            hasSignal = true
        }
        val existingDate = existing.booking_date
        val incomingDate = incoming.bookingDate
        if (existingDate != null && incomingDate != null) {
            if (existingDate == incomingDate) {
                score += 100
                hasSignal = true
            } else if (withinDays(existingDate, incomingDate, PENDING_DATE_PROXIMITY_DAYS)) {
                score += 50
                hasSignal = true
            }
        }
        val counterpartyMatch = incoming.counterpartyNormalized.isNotEmpty() &&
            counterpartyNormalized(existing) == incoming.counterpartyNormalized
        if (counterpartyMatch) {
            score += 40
        }
        val remittanceMatch = incoming.remittanceJson != null &&
            existing.remittance_information == incoming.remittanceJson
        if (remittanceMatch) {
            score += 30
        }
        val amountMatch = normalizeAmount(existing.amount) == normalizeAmount(incoming.amount)
        if (amountMatch) {
            score += 20
            // A same-amount + same-counterparty/remittance movement is a
            // plausible promotion match even when the booking date drifted
            // beyond the proximity window; a counterparty alone is NOT (many
            // unrelated transactions share a merchant name and direction).
            if (counterpartyMatch || remittanceMatch) hasSignal = true
        }
        if (existing.value_date != null && existing.value_date == incoming.valueDate) {
            score += 10
        }
        return if (hasSignal) score else 0
    }

    // ------------------------------------------------------------------
    // Writes
    // ------------------------------------------------------------------

    private fun updateFields(id: Long, tx: IncomingTx, effectiveReference: String?, nowMillis: Long) {
        database.transactionsQueries.updateTransactionFields(
            status = tx.status,
            amount = tx.amount,
            currency = tx.currency,
            credit_debit_indicator = tx.indicator,
            entry_reference = effectiveReference,
            booking_date = tx.bookingDate,
            value_date = tx.valueDate,
            transaction_date = tx.transactionDate,
            creditor_name = tx.creditorName,
            debtor_name = tx.debtorName,
            creditor_account_iban = tx.creditorIban,
            debtor_account_iban = tx.debtorIban,
            remittance_information = tx.remittanceJson,
            balance_after_amount = tx.balanceAfterAmount,
            balance_after_currency = tx.balanceAfterCurrency,
            bank_transaction_code = tx.bankTransactionCode,
            merchant_category_code = tx.merchantCategoryCode,
            reference_number = tx.referenceNumber,
            reference_number_schema = tx.referenceNumberSchema,
            exchange_rate = tx.exchangeRate,
            note = tx.note,
            creditor_other_identification = tx.creditorOtherIdentification,
            creditor_other_scheme = tx.creditorOtherScheme,
            debtor_other_identification = tx.debtorOtherIdentification,
            debtor_other_scheme = tx.debtorOtherScheme,
            content_hash = tx.contentHash,
            pending_absence_streak = 0L,
            updated_at = nowMillis,
            id = id,
        )
    }

    private fun insert(accountId: Long, tx: IncomingTx, syncLogId: Long?, nowMillis: Long) {
        database.transactionsQueries.insertTransactionWithIdentity(
            account_id = accountId,
            status = tx.status,
            amount = tx.amount,
            currency = tx.currency,
            credit_debit_indicator = tx.indicator,
            entry_reference = tx.entryReference,
            booking_date = tx.bookingDate,
            value_date = tx.valueDate,
            transaction_date = tx.transactionDate,
            creditor_name = tx.creditorName,
            debtor_name = tx.debtorName,
            creditor_account_iban = tx.creditorIban,
            debtor_account_iban = tx.debtorIban,
            remittance_information = tx.remittanceJson,
            balance_after_amount = tx.balanceAfterAmount,
            balance_after_currency = tx.balanceAfterCurrency,
            bank_transaction_code = tx.bankTransactionCode,
            merchant_category_code = tx.merchantCategoryCode,
            reference_number = tx.referenceNumber,
            reference_number_schema = tx.referenceNumberSchema,
            exchange_rate = tx.exchangeRate,
            note = tx.note,
            creditor_other_identification = tx.creditorOtherIdentification,
            creditor_other_scheme = tx.creditorOtherScheme,
            debtor_other_identification = tx.debtorOtherIdentification,
            debtor_other_scheme = tx.debtorOtherScheme,
            content_hash = tx.contentHash,
            pending_absence_streak = 0L,
            sync_log_id = syncLogId,
            created_at = nowMillis,
            updated_at = nowMillis,
        )
    }

    // ------------------------------------------------------------------
    // Normalization
    // ------------------------------------------------------------------

    /** Wire entry reduced to the values stored + the identity/match keys. */
    private data class IncomingTx(
        val status: String,
        val amount: String,
        val currency: String,
        val indicator: String,
        val entryReference: String?,
        val bookingDate: String?,
        val valueDate: String?,
        val transactionDate: String?,
        val creditorName: String?,
        val debtorName: String?,
        val creditorIban: String?,
        val debtorIban: String?,
        val remittanceJson: String?,
        val balanceAfterAmount: String?,
        val balanceAfterCurrency: String?,
        val bankTransactionCode: String?,
        // Record-everything capture fields (design D9): stored verbatim, never
        // part of identity (the content hash excludes them) or the API payload.
        val merchantCategoryCode: String?,
        val referenceNumber: String?,
        val referenceNumberSchema: String?,
        val exchangeRate: String?,
        val note: String?,
        val creditorOtherIdentification: String?,
        val creditorOtherScheme: String?,
        val debtorOtherIdentification: String?,
        val debtorOtherScheme: String?,
        val contentHash: String,
        val counterpartyNormalized: String,
    ) {
        val isPending: Boolean get() = status == PENDING_STATUS
    }

    private fun normalize(resource: TransactionResource): IncomingTx {
        val status = resource.status?.trim()?.uppercase()
            ?.takeUnless { it.isEmpty() }
            ?: OTHER_STATUS
        val indicator = resource.creditDebitIndicator?.trim()?.uppercase().orEmpty()
        val amount = TransactionSign.displayAmount(
            resource.transactionAmount?.amount,
            resource.creditDebitIndicator,
        )
        val currency = resource.transactionAmount?.currency?.trim()?.uppercase().orEmpty()
        val entryReference = resource.entryReference?.trim()?.takeUnless { it.isEmpty() }
        val bookingDate = resource.bookingDate?.trim()?.takeUnless { it.isEmpty() }
        val valueDate = resource.valueDate?.trim()?.takeUnless { it.isEmpty() }
        val transactionDate = resource.transactionDate?.trim()?.takeUnless { it.isEmpty() }
        val creditorName = resource.creditor?.name?.trim()?.takeUnless { it.isEmpty() }
        val debtorName = resource.debtor?.name?.trim()?.takeUnless { it.isEmpty() }
        val creditorIban = resource.creditorAccount?.iban?.trim()?.takeUnless { it.isEmpty() }
        val debtorIban = resource.debtorAccount?.iban?.trim()?.takeUnless { it.isEmpty() }
        val remittanceJson = if (resource.remittanceInformation.isEmpty()) {
            null
        } else {
            Json.encodeToString(ListSerializer(String.serializer()), resource.remittanceInformation)
        }
        val counterpartyNormalized = normalizeName(creditorName ?: debtorName)
        // Content-hash composition is FROZEN: the capture fields below are
        // deliberately excluded — folding them in would re-key every
        // NULL-reference row and duplicate hoovered history on the next
        // re-fetch (task 2.7's hash-stability guard).
        val contentHash = sha256(
            listOf(
                normalizeAmount(amount),
                currency,
                indicator,
                bookingDate.orEmpty(),
                counterpartyNormalized,
                remittanceJson.orEmpty(),
            ).joinToString(CONTENT_HASH_SEPARATOR),
        )
        return IncomingTx(
            status = status,
            amount = amount,
            currency = currency,
            indicator = indicator,
            entryReference = entryReference,
            bookingDate = bookingDate,
            valueDate = valueDate,
            transactionDate = transactionDate,
            creditorName = creditorName,
            debtorName = debtorName,
            creditorIban = creditorIban,
            debtorIban = debtorIban,
            remittanceJson = remittanceJson,
            balanceAfterAmount = resource.balanceAfterTransaction?.amount?.trim()?.takeUnless { it.isEmpty() },
            balanceAfterCurrency = resource.balanceAfterTransaction?.currency?.trim()?.takeUnless { it.isEmpty() },
            bankTransactionCode = formatBankTransactionCode(resource.bankTransactionCode),
            // Captured verbatim: no trimming/normalization — the policy stores
            // what the ASPSP sent, and no identity or lookup consumes them.
            merchantCategoryCode = resource.merchantCategoryCode,
            referenceNumber = resource.referenceNumber,
            referenceNumberSchema = resource.referenceNumberSchema,
            exchangeRate = resource.exchangeRate?.exchangeRate,
            note = resource.note,
            creditorOtherIdentification = resource.creditorAccount?.other?.identification,
            creditorOtherScheme = resource.creditorAccount?.other?.schemeName,
            debtorOtherIdentification = resource.debtorAccount?.other?.identification,
            debtorOtherScheme = resource.debtorAccount?.other?.schemeName,
            contentHash = contentHash,
            counterpartyNormalized = counterpartyNormalized,
        )
    }

    private fun counterpartyNormalized(row: Transactions): String =
        normalizeName(row.creditor_name ?: row.debtor_name)

    private fun normalizeName(name: String?): String =
        name?.lowercase()?.replace(WHITESPACE, " ")?.trim().orEmpty()

    /** Normalizes a decimal string for hash/equality (drops leading +, trailing zeros). */
    private fun normalizeAmount(amount: String): String {
        val trimmed = amount.trim()
        if (trimmed.isEmpty()) return trimmed
        return runCatching { BigDecimal(trimmed).stripTrailingZeros().toPlainString() }
            .getOrDefault(trimmed)
    }

    private fun withinDays(first: String, second: String, days: Long): Boolean =
        runCatching {
            abs(LocalDate.parse(first).toEpochDay() - LocalDate.parse(second).toEpochDay()) <= days
        }.getOrDefault(false)

    private fun formatBankTransactionCode(code: BankTransactionCode?): String? {
        code ?: return null
        val parts = listOfNotNull(code.code, code.subCode)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (parts.isNotEmpty()) return parts.joinToString("/")
        return code.description?.trim()?.takeUnless { it.isEmpty() }
    }

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte) }

    companion object {
        /** Wire status of the pending overlay. */
        const val PENDING_STATUS = "PDNG"

        /** Fallback status for a malformed entry missing its status. */
        const val OTHER_STATUS = "OTHR"

        /** Consecutive successful-fetch absences that delete a pending row. */
        const val ABSENCE_DELETE_THRESHOLD = 2

        /** Booking-date proximity treated as a pending-match signal. */
        private const val PENDING_DATE_PROXIMITY_DAYS = 3L

        private const val CONTENT_HASH_SEPARATOR = "\u0000"
        private val WHITESPACE = Regex("\\s+")
    }
}
