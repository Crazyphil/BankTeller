package it.kapfer.bankteller.sync

import io.ktor.server.application.call
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import it.kapfer.bankteller.database.SelectPrimaryFirstPage
import it.kapfer.bankteller.database.SelectPrimaryPage
import it.kapfer.bankteller.database.SelectFutureZoneDated
import it.kapfer.bankteller.database.SelectFutureZoneUndated
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * `GET /api/transactions` (transaction-sync task 4.1; spec:
 * transaction-overview — windowed transaction feed): the Transactions tab's
 * data source.
 *
 * - **Keyset pagination** on `(booking_date, id)` — the cursor is the opaque
 *   Base64 of `"<booking_date>|<id>"`; rows inserted before the cursor
 *   position (a sync landing newer transactions) never shift a following
 *   window: the keyset comparison is against the cursor row, not an offset.
 *   ~50 rows per window.
 * - **Serving rule** (spec: transaction-history — status classes): the
 *   primary stream serves BOOK + PDNG (past-dated pending included); SCHD
 *   lives in the separate future-zone payload (dated sections ASC + the
 *   complete undated set); CNCL/HOLD/RJCT/OTHR are stored but NEVER served.
 *   The status filter narrows within the served classes only.
 * - **Filters** (all optional, echoed back in `filters`): `accounts`
 *   (comma-separated ids), `date_from`/`date_to` (inclusive), `status`
 *   (booked|pending — the served-class subset), `search` (free text across
 *   counterparty name/IBAN/remittance + normalized numeric amount compare).
 * - **Envelope**: `next_cursor`, `total_count` (the filter's total matching
 *   count — not just the window), per-row account/bank discriminators,
 *   `local_copy` flag, `balance_after`, promotion marker; the future zone
 *   rides only on cursor-less (first-page) requests.
 * - **Full unmasked counterparty IBAN** (user ruling, post-implementation —
 *   task 9.8): the API ships the counterparty's FULL IBAN; this is a
 *   single-user self-hosted panel rendering the operator's own
 *   counterparties. Dashboard cards keep masked sublines as a density
 *   choice, not a privacy one.
 * - **Additive-contract extension pattern** (task 4.2): unknown query
 *   parameters pass through ignored — future filters (`tag`, automation
 *   references) extend the route without breaking existing callers; the
 *   route test suite pins the pass-through behavior.
 *
 * All responses use the kotlinx.serialization JSON DSL (buildJsonObject) —
 * the same convention as SyncRoutes. Mounted in Application.kt's routing
 * block; authenticated by the SessionAuth plugin (all API routes except
 * login/logout).
 */
fun Route.transactionsRoutes(engine: BalanceSyncEngine) {
    get("/api/transactions") {
        val database = engine.database

        // ---- Filters (absent = unset; every param optional) ----
        // Account selection: repeated `account_id` params (the SPA's
        // multi-select form) or the comma-separated `accounts` form — both
        // accepted, either alone satisfies the filter. A parameter that is
        // PRESENT but carries no valid ids is an EXPLICIT EMPTY SELECTION
        // (task 9.13, user ruling): a valid filter matching no rows, never
        // reinterpreted as "all". Absent → ALL accounts.
        val accountIdParams = call.request.queryParameters.getAll("account_id")
        val accountsParam = call.request.queryParameters["accounts"]
        val accountIds: List<Long>? = (
            accountIdParams ?: accountsParam?.let { listOf(it) }
            )
            ?.flatMap { it.split(',') }
            ?.mapNotNull { it.trim().toLongOrNull() }
            ?.distinct()
        val dateFrom = call.request.queryParameters["date_from"]?.takeIf { it.isNotBlank() }
        val dateTo = call.request.queryParameters["date_to"]?.takeIf { it.isNotBlank() }
        // The status filter's served-class vocabulary (BOOK/PDNG only —
        // CNCL/HOLD/RJCT/OTHR are never served; SCHD is the future zone).
        // Both vocabularies accepted: the request-form (booked/pending) and
        // the stored-class form (BOOK/PDNG — the SPA's picker sends these).
        val statusWire = call.request.queryParameters["status"]
        val status = when (statusWire?.uppercase()) {
            "BOOKED", "BOOK" -> "BOOK"
            "PENDING", "PDNG" -> "PDNG"
            else -> null
        }
        val search = call.request.queryParameters["search"]?.takeIf { it.isNotBlank() }

        // ---- Explicit empty selection (task 9.13, user ruling): the
        // account filter parameter was PRESENT but carries no valid ids —
        // a valid filter matching no rows, never reinterpreted as "all".
        // The ordinary zero-row envelope answers both the primary stream
        // and the zone=upcoming request (empty future zone; no cursor;
        // count 0). Short-circuits before any query: SQLDelight's
        // `IN :accountIds` with an empty collection would build invalid
        // SQL — and no query is needed to know the result is empty.
        if (accountIds != null && accountIds.isEmpty()) {
            call.respond(
                emptyTransactionsEnvelope(accountIds, dateFrom, dateTo, statusWire, search),
            )
            return@get
        }

        // The account filter's resolved set: the request's selection, or
        // every account id when no filter is set (the queries take an IN
        // collection; an empty set would match nothing — the no-filter view
        // is ALL accounts).
        val accountFilter: Collection<Long> = accountIds
            ?: database.transactionsQueries.selectAllAccountIds().executeAsList()

        // ---- Zero live accounts (B6): a database with no accounts yields an
        // empty resolved filter. SQLDelight would render `IN ()` — tolerated
        // by SQLite only by accident. Respond the ordinary empty envelope
        // WITHOUT executing the IN () query. (A present-but-empty selection
        // already short-circuited above.)
        if (accountFilter.isEmpty()) {
            call.respond(
                emptyTransactionsEnvelope(accountIds, dateFrom, dateTo, statusWire, search),
            )
            return@get
        }

        // ---- Future-zone request (spec: transaction-history — the zone is
        // a separate payload): zone=upcoming returns ALL future-dated
        // pending/scheduled rows in dated order plus the complete undated
        // set, same filters applied, never windowed ----
        if (call.request.queryParameters["zone"]?.equals("upcoming", ignoreCase = true) == true) {
            // A booked-only filter empties the zone by definition (its
            // rows are PDNG/SCHD only — the spec's serving contract).
            if (status == "BOOK") {
                call.respond(
                    emptyTransactionsEnvelope(accountIds, dateFrom, dateTo, statusWire, search),
                )
                return@get
            }
            val today = TransactionsRoutes.today()
            // The zone's status semantics (task 9.18, user ruling): the UI
            // renders EVERY zone row (PDNG and SCHD alike) with its Pending
            // pill, so a pending filter selects the zone's COMPLETE set —
            // the zone narrows by status only via booked, which empties it
            // by definition (short-circuited above). The former PDNG-only
            // zone narrowing is removed.
            val dated = database.transactionsQueries.selectFutureZoneDated(
                afterDate = today,
                accountIds = accountFilter,
                fromDate = dateFrom,
                toDate = dateTo,
                status = null,
                search = search,
            ).executeAsList().map { it.toRow() }
            // Undated rows never ride under a date filter (task 9.17, user
            // ruling): an undated entry has no date at all and cannot
            // qualify for ANY date range — the header count and the
            // rendered rows tell the same story.
            val undated = if (dateFrom == null && dateTo == null) {
                database.transactionsQueries.selectFutureZoneUndated(
                    accountIds = accountFilter,
                    status = null,
                    search = search,
                ).executeAsList().map { it.toRow() }
            } else {
                emptyList()
            }
            call.respond(
                buildJsonObject {
                    put("transactions", buildJsonArray {
                        // Soonest first (the timeline's future zone reads
                        // chronologically from today): dated rows ASC, then
                        // the undated set.
                        for (row in dated) add(row.toJson())
                        for (row in undated) add(row.toJson())
                    })
                    // The zone is never windowed — no cursor, and the
                    // count is the zone's own size (the envelope's
                    // total_count refers to the primary stream; here the
                    // rows ARE the zone).
                    put("next_cursor", JsonNull)
                    put("total_count", (dated.size + undated.size).toLong())
                    put("filters", transactionsFiltersJson(accountIds, dateFrom, dateTo, statusWire, search))
                    put("future_zone", buildJsonObject {
                        put("dated", buildJsonArray {
                            for (row in dated) add(row.toJson())
                        })
                        put("undated", buildJsonArray {
                            for (row in undated) add(row.toJson())
                        })
                    })
                },
            )
            return@get
        }

        // ---- Keyset cursor ----
        val cursor = parseTransactionsCursor(call.request.queryParameters["cursor"])

        // ---- Primary stream window (lookahead +1 tells hasNext) ----
        // The stream is booking_date-keyed; `today` keys the serving rule's
        // future-zone exclusion (future-dated pending rides the zone only).
        val today = TransactionsRoutes.today()
        val rows: List<TransactionRow> = if (cursor == null) {
            database.transactionsQueries.selectPrimaryFirstPage(
                fromDate = dateFrom,
                toDate = dateTo,
                status = status,
                search = search,
                accountIds = accountFilter,
                today = today,
                limit = (PAGE_SIZE + 1).toLong(),
            ).executeAsList().map { it.toRow() }
        } else {
            database.transactionsQueries.selectPrimaryPage(
                cursorDate = cursor.first,
                cursorId = cursor.second,
                fromDate = dateFrom,
                toDate = dateTo,
                status = status,
                search = search,
                accountIds = accountFilter,
                today = today,
                limit = (PAGE_SIZE + 1).toLong(),
            ).executeAsList().map { it.toRow() }
        }
        val hasMore = rows.size > PAGE_SIZE
        val window = rows.take(PAGE_SIZE)
        val nextCursorRow = window.lastOrNull()?.takeIf { hasMore }

        // ---- Total matching count (the filter's total, not the window) ----
        val totalCount = database.transactionsQueries.countPrimary(
            fromDate = dateFrom,
            toDate = dateTo,
            status = status,
            search = search,
            accountIds = accountFilter,
            today = today,
        ).executeAsOne()

        // ---- Future zone rides along on first pages (the SPA's separate
        // zone=upcoming request is the zone's own payload; this embedded
        // copy keeps the envelope's contract for callers that want both) ----
        val futureDated = mutableListOf<TransactionRow>()
        val futureUndated = mutableListOf<TransactionRow>()
        // Same zone semantics as the zone=upcoming branch above (tasks
        // 9.17/9.18, user rulings): a pending filter keeps the zone's
        // COMPLETE set (the UI badges every zone row Pending), and undated
        // rows never ride under a date filter (no date at all qualifies for
        // no range).
        if (cursor == null && status != "BOOK") {
            futureDated.addAll(
                database.transactionsQueries.selectFutureZoneDated(
                    afterDate = today,
                    accountIds = accountFilter,
                    fromDate = dateFrom,
                    toDate = dateTo,
                    status = null,
                    search = search,
                ).executeAsList().map { it.toRow() },
            )
            if (dateFrom == null && dateTo == null) {
                futureUndated.addAll(
                    database.transactionsQueries.selectFutureZoneUndated(
                        accountIds = accountFilter,
                        status = null,
                        search = search,
                    ).executeAsList().map { it.toRow() },
                )
            }
        }

        // ---- Envelope ----
        call.respond(
            buildJsonObject {
                put("transactions", buildJsonArray {
                    for (row in window) add(row.toJson())
                })
                // Opaque cursor: Base64("<booking_date>|<id>"); null on the
                // last window.
                put("next_cursor", nextCursorRow?.let {
                    JsonPrimitive(encodeTransactionsCursor(it.bookingDate, it.id))
                } ?: JsonNull)
                put("total_count", totalCount)
                put("filters", transactionsFiltersJson(accountIds, dateFrom, dateTo, statusWire, search))
                put("future_zone", buildJsonObject {
                    put("dated", buildJsonArray {
                        for (row in futureDated) add(row.toJson())
                    })
                    put("undated", buildJsonArray {
                        for (row in futureUndated) add(row.toJson())
                    })
                })
            },
        )
    }
}

/**
 * The filters echo every envelope shares — exactly the request's own
 * vocabulary (booked/pending, comma-joined account ids). Absent params stay
 * absent; an explicit empty account selection echoes `accounts: ""`.
 */
private fun transactionsFiltersJson(
    accountIds: List<Long>?,
    dateFrom: String?,
    dateTo: String?,
    statusWire: String?,
    search: String?,
): kotlinx.serialization.json.JsonObject = buildJsonObject {
    accountIds?.let { put("accounts", it.joinToString(",")) }
    dateFrom?.let { put("date_from", it) }
    dateTo?.let { put("date_to", it) }
    statusWire?.let { put("status", it) }
    search?.let { put("search", it) }
}

/**
 * The ordinary empty envelope (no rows, no cursor, count 0, filters echoed,
 * empty future zone) — the single shape for the explicit-empty selection
 * (task 9.13) and the zero-account database (B6), so neither has to execute
 * a query with an empty `IN ()` collection.
 */
private fun emptyTransactionsEnvelope(
    accountIds: List<Long>?,
    dateFrom: String?,
    dateTo: String?,
    statusWire: String?,
    search: String?,
): kotlinx.serialization.json.JsonObject = buildJsonObject {
    put("transactions", buildJsonArray {})
    put("next_cursor", JsonNull)
    put("total_count", 0L)
    put("filters", transactionsFiltersJson(accountIds, dateFrom, dateTo, statusWire, search))
    put("future_zone", buildJsonObject {
        put("dated", buildJsonArray {})
        put("undated", buildJsonArray {})
    })
}

/** Rows per window (spec: ~50). */
private const val PAGE_SIZE = 50

/** Server clock isolated for tests. */
internal object TransactionsRoutes {
    fun today(): String = java.time.LocalDate.now().toString()
}

/** One transaction row, normalized across the five generated query types. */
internal data class TransactionRow(
    val id: Long,
    val accountId: Long,
    val accountName: String?,
    val bankName: String?,
    val status: String,
    val amount: String,
    val currency: String,
    val creditDebitIndicator: String,
    val bookingDate: String?,
    val valueDate: String?,
    val transactionDate: String?,
    val creditorName: String?,
    val debtorName: String?,
    val creditorAccountIban: String?,
    val debtorAccountIban: String?,
    val remittanceInformation: String?,
    val balanceAfterAmount: String?,
    val balanceAfterCurrency: String?,
    val bankTransactionCode: String?,
    val promotedFromStatus: String?,
    val promotedPreviousAmount: String?,
    val inConsent: Long,
)

private fun SelectPrimaryFirstPage.toRow() = TransactionRow(
    id, account_id, account_name, bank_name, status, amount, currency,
    credit_debit_indicator, booking_date, value_date, transaction_date,
    creditor_name, debtor_name, creditor_account_iban, debtor_account_iban,
    remittance_information, balance_after_amount, balance_after_currency,
    bank_transaction_code, promoted_from_status, promoted_previous_amount,
    in_consent,
)

private fun SelectPrimaryPage.toRow() = TransactionRow(
    id, account_id, account_name, bank_name, status, amount, currency,
    credit_debit_indicator, booking_date, value_date, transaction_date,
    creditor_name, debtor_name, creditor_account_iban, debtor_account_iban,
    remittance_information, balance_after_amount, balance_after_currency,
    bank_transaction_code, promoted_from_status, promoted_previous_amount,
    in_consent,
)

private fun SelectFutureZoneDated.toRow() = TransactionRow(
    id, account_id, account_name, bank_name, status, amount, currency,
    credit_debit_indicator, booking_date, value_date, transaction_date,
    creditor_name, debtor_name, creditor_account_iban, debtor_account_iban,
    remittance_information, balance_after_amount, balance_after_currency,
    bank_transaction_code, promoted_from_status, promoted_previous_amount,
    in_consent,
)

private fun SelectFutureZoneUndated.toRow() = TransactionRow(
    id, account_id, account_name, bank_name, status, amount, currency,
    credit_debit_indicator, booking_date, value_date, transaction_date,
    creditor_name, debtor_name, creditor_account_iban, debtor_account_iban,
    remittance_information, balance_after_amount, balance_after_currency,
    bank_transaction_code, promoted_from_status, promoted_previous_amount,
    in_consent,
)

/** One transaction row's JSON (the shared shape for stream + future zone). */
internal fun TransactionRow.toJson(): kotlinx.serialization.json.JsonObject = buildJsonObject {
    put("id", id)
    put("account_id", accountId)
    put("account_name", accountName)
    put("bank_name", bankName)
    put("status", status)
    put("amount", amount)
    put("currency", currency)
    put("credit_debit_indicator", creditDebitIndicator)
    bookingDate?.let { put("booking_date", it) }
    valueDate?.let { put("value_date", it) }
    transactionDate?.let { put("transaction_date", it) }
    // Counterparty is direction-aware (B2): on a DEBIT (DBIT) the creditor is
    // the payee — the counterparty; on a CREDIT (CRDT) the debtor is the
    // payer — the counterparty. Single-sided rows fall back to whichever side
    // the payload carried (unchanged behavior).
    val isCredit = creditDebitIndicator.equals("CRDT", ignoreCase = true)
    val counterpartyName = if (isCredit) debtorName ?: creditorName else creditorName ?: debtorName
    val counterpartyIban =
        if (isCredit) debtorAccountIban ?: creditorAccountIban else creditorAccountIban ?: debtorAccountIban
    counterpartyName?.let { put("counterparty_name", it) }
    // Counterparty IBAN — shipped in full: this is a single-user self-hosted
    // panel and the operator's own data must come back unmasked.
    counterpartyIban?.let { put("counterparty_iban", it) }
    put("remittance_information", decodeRemittanceArray(remittanceInformation))
    balanceAfterAmount?.let { put("balance_after_transaction", it) }
    balanceAfterCurrency?.let { put("balance_after_currency", it) }
    // bank_transaction_code: deliberately NOT emitted — technical matching
    // data kept internal (task 9.2 ruling g: the bank reference never
    // reaches the UI; the code stays stored and searchable server-side).
    promotedFromStatus?.let {
        put(
            "promoted",
            buildJsonObject {
                put("from_status", it)
                promotedPreviousAmount?.let { prev -> put("previous_amount", prev) }
            },
        )
    }
    put("is_local_copy", inConsent == 0L)
}

/** Cursor encode/decode — opaque to the client, `"<date>|<id>"` Base64. */
internal fun encodeTransactionsCursor(bookingDate: String?, id: Long): String =
    java.util.Base64.getEncoder().encodeToString("${bookingDate ?: ""}|$id".toByteArray())

internal fun parseTransactionsCursor(raw: String?): Pair<String?, Long>? {
    if (raw.isNullOrBlank()) return null
    val decoded = runCatching {
        String(java.util.Base64.getDecoder().decode(raw))
    }.getOrNull() ?: return null
    val sep = decoded.lastIndexOf('|')
    if (sep < 0) return null
    val date = decoded.substring(0, sep).takeIf { it.isNotEmpty() }
    val id = decoded.substring(sep + 1).toLongOrNull() ?: return null
    return date to id
}

/**
 * Remittance (stored as an order-preserving JSON array text) → a JSON array
 * in the response. Tolerant: a malformed/null store degrades to an empty
 * array, never a broken response.
 */
private fun decodeRemittanceArray(stored: String?): kotlinx.serialization.json.JsonArray =
    runCatching {
        Json.parseToJsonElement(stored ?: "[]") as kotlinx.serialization.json.JsonArray
    }.getOrDefault(kotlinx.serialization.json.JsonArray(emptyList()))
