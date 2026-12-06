package it.kapfer.bankteller.enablebanking

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonTransformingSerializer

sealed class ApplicationVerificationResult {
    data class Success(val active: Boolean) : ApplicationVerificationResult()
    data object InvalidCredentials : ApplicationVerificationResult()
    data class Error(val statusCode: Int?, val message: String) : ApplicationVerificationResult()
}

// --- Section 4 public types (spec: enable-banking-client) ---

/** An ASPSP (bank) as returned by `GET /aspsps`. Banks are identified by the {name, country} pair — the EB API has no ASPSP UID. */
@Serializable
data class Aspssp(
    val name: String,
    val country: String,
    val bic: String = "",
    val logo: String = "",
    @SerialName("psu_types")
    val psuTypes: List<String> = emptyList(),
    @SerialName("maximum_consent_validity")
    val maximumConsentValidity: Long = 0L,
    /** Sandbox-only test credentials. Null when absent — absence is ambiguous (some
     *  credential-less sandbox banks lack it), so consumers must NOT treat null as
     *  "not sandbox-capable". */
    val sandbox: SandboxInfo? = null,
)

/** Sandbox test credentials for an ASPSP (present only in the sandbox environment). */
@Serializable
data class SandboxInfo(
    val users: List<SandboxUser> = emptyList(),
)

/** A single sandbox test user credential. */
@Serializable
data class SandboxUser(
    val username: String = "",
    val password: String = "",
    val otp: String? = null,
)

sealed class AspsspListResult {
    data class Ok(val aspsps: List<Aspssp>) : AspsspListResult()
    data class Error(val statusCode: Int?, val errorCode: String?, val message: String) : AspsspListResult()
}

/** Wrapper for the data-plane `GET /aspsps` response: `{"aspsps": [...]}`. */
@Serializable
data class AspspsResponse(val aspsps: List<Aspssp>)

/** Access scope for `POST /auth`. `validUntil` is RFC3339; defaults request balances + transactions. */
@Serializable
data class Access(
    @SerialName("valid_until")
    val validUntil: String,
    val balances: Boolean = true,
    val transactions: Boolean = true,
)

sealed class StartAuthResult {
    data class Ok(val url: String, val authorizationId: String, val psuIdHash: String) : StartAuthResult()
    data class Error(val statusCode: Int?, val errorCode: String?, val message: String) : StartAuthResult()
}

/**
 * An account resource as returned in the `POST /sessions` response's `accounts[]`.
 *
 * `identification_hash` is Enable Banking's primary cross-session account match
 * key (documented as usable "for matching accounts between multiple sessions
 * (even in case the sessions are authorized by different PSUs)") — REQUIRED by
 * EB's schema; nullable in BankTeller's type only because a malformed response
 * could drop it (a null value never means an account lacking identity). The
 * parser is tolerant of unknown fields but MUST NOT drop `identification_hash`.
 */
@Serializable
data class AccountResource(
    val uid: String? = null,
    val iban: String? = null,
    val currency: String? = null,
    val name: String? = null,
    @SerialName("identification_hash")
    val identificationHash: String? = null,
)

sealed class AuthorizeSessionResult {
    data class Ok(
        val sessionId: String,
        val accounts: List<AccountResource>,
        val aspsp: Aspssp?,
        val psuType: String?,
        val access: Access?,
    ) : AuthorizeSessionResult()
    data class Error(val statusCode: Int?, val errorCode: String?, val message: String) : AuthorizeSessionResult()
}

// --- Account-overview public types (spec: enable-banking-client) ---

/** PSU context headers for user-triggered data-plane calls. Null members are omitted. */
data class PsuHeaders(
    val ipAddress: String? = null,
    val userAgent: String? = null,
) {
    companion object {
        private val ipv4Regex = Regex("""^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$""")
        private val ipv6Regex = Regex("""^[0-9a-fA-F:]+$""")

        /**
         * EB rejects the `Psu-Ip-Address` header with 422 unless it is a valid
         * IPv4 or IPv6 literal. Behind container port mappings the engine's
         * remote host can surface as a non-literal (host header, zone-scoped
         * or mapped form) — sanitize strictly and return null (header omitted)
         * for anything that is not a plain IP literal.
         *
         * IPv4-mapped IPv6 (`::ffff:127.0.0.1`) is NORMALIZED to its embedded
         * IPv4 literal: an accepted-on-IPv6-socket IPv4 peer surfaces in the
         * mapped form (podman/Docker bridge port forwarding does this
         * intermittently per connection), and it is unambiguously the same
         * address — rejecting it omits the header entirely and EB answers
         * 422 "PSU header psu-ip-address is not provided" (observed on
         * container deployments: some initial imports succeed, some fail
         * identically, keyed only by which socket family the connection
         * landed on).
         */
        fun sanitizeIpAddress(ip: String?): String? {
            if (ip.isNullOrBlank()) return null
            var trimmed = ip.trim().removePrefix("[").removeSuffix("]")
            // IPv4-mapped IPv6, dotted form (::ffff:a.b.c.d): extract the
            // embedded IPv4 and continue validation on it. The prefix
            // occupies indices 0..6, so a mapped literal carries NO
            // further colons after it — indexOf(':', 7) must be -1 (the
            // embedded dotted quad itself has none).
            if (trimmed.length > 7 && trimmed.startsWith("::ffff:") &&
                trimmed.indexOf(':', 7) == -1
            ) {
                val embedded = trimmed.removePrefix("::ffff:")
                if (ipv4Regex.matchEntire(embedded) != null) {
                    trimmed = embedded
                }
            }
            val v4 = ipv4Regex.matchEntire(trimmed)
            if (v4 != null && v4.groupValues.drop(1).all { it.toInt() in 0..255 }) return trimmed
            // Pragmatic IPv6 literal check: only hex digits and colons, at
            // least two colon groups, at most one "::" run, and never a
            // dangling single colon at either end (a valid literal ends in
            // a hex group or a "::" compression run, never a lone ":").
            if (trimmed.endsWith(":") && !trimmed.endsWith("::")) return null
            if (trimmed.startsWith(":") && !trimmed.startsWith("::")) return null
            if (trimmed.contains(':') && ipv6Regex.matchEntire(trimmed) != null) {
                val doubleColon = trimmed.split("::").size - 1
                if (trimmed.count { it == ':' } >= 2 && doubleColon <= 1) return trimmed
            }
            return null
        }
    }
}

/**
 * A single balance entry from `GET /accounts/{uid}/balances` (Berlin Group
 * semantics). Wire format is SNAKE_CASE per EB's OpenAPI `BalanceResource`
 * (`balance_amount`, `balance_type`, `reference_date`) — verified against
 * https://enablebanking.com/docs/api/reference/enablebanking-api.yaml.
 */
@Serializable
data class BalanceEntry(
    @SerialName("balance_type")
    val balanceType: String? = null,
    @SerialName("balance_amount")
    val balanceAmount: BalanceAmount? = null,
    @SerialName("reference_date")
    val referenceDate: String? = null,
    @SerialName("last_change_date_time")
    val lastChangeDateTime: String? = null,
)

@Serializable
data class BalanceAmount(
    val currency: String? = null,
    val amount: String? = null,
)

sealed class BalancesResult {
    data class Ok(val balances: List<BalanceEntry>) : BalancesResult()
    data class Error(val statusCode: Int?, val errorCode: String?, val message: String) : BalancesResult()
}

/** Wrapper for the `GET /accounts/{uid}/balances` response: `{"balances": [...]}`. */
@Serializable
private data class BalancesResponse(val balances: List<BalanceEntry> = emptyList())

// --- Transaction fetching public types (spec: enable-banking-client) ---

/**
 * Amount with currency as used by `transaction_amount` and
 * `balance_after_transaction`. `amount` is kept as the raw signed string from
 * the wire — the client never normalizes it (sign/indicator reconciliation is
 * a persistence-layer concern, design D8).
 */
@Serializable
data class TransactionAmount(
    val currency: String? = null,
    val amount: String? = null,
)

/** Party identification on a transaction (`creditor` / `debtor`); only the name is captured. */
@Serializable
data class TransactionParty(
    val name: String? = null,
)

/**
 * Account identification on a transaction (`creditor_account` / `debtor_account`):
 * the IBAN plus, where the ASPSP provides one, the non-IBAN [other] identifier
 * (record-everything capture, design D9).
 */
@Serializable
data class TransactionAccount(
    val iban: String? = null,
    val other: OtherAccountIdentification? = null,
)

/**
 * The non-IBAN account identifier on a transaction's `creditor_account` /
 * `debtor_account` (EB's `AccountIdentification.other`, a `GenericIdentification`).
 *
 * Captured under the record-everything policy (design D9): it is the reliable
 * counterparty account identity for accounts where an IBAN cannot identify the
 * account. Only `identification` and `scheme_name` are parsed — EB's optional
 * `issuer` member is deliberately not captured (no consumer), and unknown
 * members are ignored per the tolerant-parsing convention.
 */
@Serializable
data class OtherAccountIdentification(
    val identification: String? = null,
    @SerialName("scheme_name")
    val schemeName: String? = null,
)

/**
 * `exchange_rate` on a transaction (EB `ExchangeRate`): the currency-exchange
 * context a bank attaches to a cross-currency transaction.
 *
 * EB's OpenAPI serializes this as an OBJECT, not a bare rate scalar — the rate
 * itself is `{"unit_currency": ..., "exchange_rate": "<string>", ...}` — so it
 * is modeled as the nested wire type (the [BankTransactionCode] precedent). The
 * rate factor is kept as the raw wire STRING, never parsed to a decimal here
 * (same no-interpretation rule as [TransactionAmount.amount]); [unitCurrency]
 * supplies the currency the factor is expressed in.
 *
 * Record-everything capture (design D9): stored for the future automation
 * engine, never surfaced in the API payload or UI.
 */
@Serializable
data class TransactionExchangeRate(
    @SerialName("unit_currency")
    val unitCurrency: String? = null,
    /** The conversion factor as the raw wire string (`1 unitCurrency = exchangeRate <amount currency>`). */
    @SerialName("exchange_rate")
    val exchangeRate: String? = null,
    @SerialName("rate_type")
    val rateType: String? = null,
    @SerialName("contract_identification")
    val contractIdentification: String? = null,
    @SerialName("instructed_amount")
    val instructedAmount: TransactionAmount? = null,
)

/**
 * `bank_transaction_code` per EB's OpenAPI `BankTransactionCode` object
 * (`description`, `code`, `sub_code`). EB's API emits this object shape; a
 * plain string would be a schema drift that fails the page (tolerant parsing
 * here covers unknown fields, per the established convention).
 */
@Serializable
data class BankTransactionCode(
    val description: String? = null,
    val code: String? = null,
    @SerialName("sub_code")
    val subCode: String? = null,
)

/**
 * A single transaction from `GET /accounts/{uid}/transactions` (EB OpenAPI
 * `Transaction`). All fields are parsed verbatim; unknown fields are ignored
 * (tolerant parsing, the established client convention). The client performs
 * no sorting, deduplication or interpretation — ordering is unspecified by the
 * API and belongs to the sync engine.
 */
@Serializable
data class TransactionResource(
    val status: String? = null,
    @SerialName("transaction_amount")
    val transactionAmount: TransactionAmount? = null,
    @SerialName("credit_debit_indicator")
    val creditDebitIndicator: String? = null,
    @SerialName("entry_reference")
    val entryReference: String? = null,
    @SerialName("booking_date")
    val bookingDate: String? = null,
    @SerialName("value_date")
    val valueDate: String? = null,
    @SerialName("transaction_date")
    val transactionDate: String? = null,
    val creditor: TransactionParty? = null,
    val debtor: TransactionParty? = null,
    @SerialName("creditor_account")
    val creditorAccount: TransactionAccount? = null,
    @SerialName("debtor_account")
    val debtorAccount: TransactionAccount? = null,
    @SerialName("remittance_information")
    val remittanceInformation: List<String> = emptyList(),
    @SerialName("balance_after_transaction")
    val balanceAfterTransaction: TransactionAmount? = null,
    @SerialName("bank_transaction_code")
    val bankTransactionCode: BankTransactionCode? = null,
    // --- Record-everything capture fields (design D9): parsed and stored, never
    // surfaced in the API payload or UI. All nullable — banks populate them unevenly.
    /** Merchant category code conforming to ISO 18245. */
    @SerialName("merchant_category_code")
    val merchantCategoryCode: String? = null,
    /** Structured payment reference (e.g. an ISO 11649 RF reference); [referenceNumberSchema] names the scheme. */
    @SerialName("reference_number")
    val referenceNumber: String? = null,
    /** The reference scheme (`INTL`, `SDDM`, `BERF`, `SEBG`, `NORF`, `FIRF`) for [referenceNumber]. */
    @SerialName("reference_number_schema")
    val referenceNumberSchema: String? = null,
    /** Currency-exchange context of a cross-currency transaction (nullable — single-currency entries carry none). */
    @SerialName("exchange_rate")
    val exchangeRate: TransactionExchangeRate? = null,
    /** Free-form internal note made by the PSU, when the ASPSP exposes one. */
    val note: String? = null,
)

/**
 * Result of a fully paginated transactions fetch. [transactions] accumulates
 * every page in wire order (empty pages contribute nothing); the fetch
 * completes only when the API returns a null continuation key, so an `Ok`
 * always means the whole series was walked.
 */
sealed class TransactionsResult {
    data class Ok(val transactions: List<TransactionResource>) : TransactionsResult()
    data class Error(val statusCode: Int?, val errorCode: String?, val message: String) : TransactionsResult()
}

/** Wrapper for a `GET /accounts/{uid}/transactions` page: `{"transactions": [...], "continuation_key": ...}`. */
@Serializable
private data class TransactionsResponse(
    val transactions: List<TransactionResource> = emptyList(),
    @SerialName("continuation_key")
    val continuationKey: String? = null,
)

/**
 * Session status from `GET /sessions/{id}` — only the fields the sync engine needs.
 *
 * `accounts` is a list of account UIDs as PLAIN STRINGS in this endpoint (unlike
 * `POST /sessions`' `authorize` response, where entries are account objects) —
 * EB's own OpenAPI declares `accounts: [string]` here. A polymorphic adapter
 * accepts both shapes defensively: strings pass through, objects yield their
 * `uid` member.
 */
@Serializable
private data class SessionResponse(
    val status: String? = null,
    val access: Access? = null,
    @Serializable(with = SessionAccountsAdapter::class)
    val accounts: List<String> = emptyList(),
)

/**
 * Accepts `accounts` entries that are either JSON strings (UID passthrough,
 * the documented `GET /sessions/{id}` shape) or objects with a `uid` member
 * (defensive, mirrors the authorize response's account resources).
 */
private object SessionAccountsAdapter :
    JsonTransformingSerializer<List<String>>(ListSerializer(String.serializer())) {
    override fun transformDeserialize(element: JsonElement): JsonElement = when (element) {
        is JsonArray -> JsonArray(element.map { entry ->
            when (entry) {
                is JsonPrimitive -> entry
                is JsonObject -> JsonPrimitive((entry["uid"] as? JsonPrimitive)?.content)
                else -> JsonNull
            }
        })
        else -> element
    }
}

sealed class SessionResult {
    data class Ok(
        val status: String?,
        val validUntil: String?,
        val accountUids: List<String>,
    ) : SessionResult()
    data class Error(val statusCode: Int?, val errorCode: String?, val message: String) : SessionResult()
}

/**
 * Outcome of `DELETE /sessions/{session_id}`. Best-effort by contract: EB
 * closes the EB-side session and the PSU's bank-side consent "automatically if
 * possible" (ASPSP-dependent — the bank-side closure is never promised).
 *
 * `Ok` covers both 200 (deleted) and 404 (already gone — the caller's purpose
 * is achieved either way). Anything else (network error, 5xx) is an honest
 * [Error] that the caller reports but never blocks user-initiated removal on.
 * No retry exists — no revocation-retry queue (spec: enable-banking-client
 * data-plane session deletion).
 */
sealed class DeleteSessionResult {
    data object Ok : DeleteSessionResult()
    data class Error(val statusCode: Int?, val errorCode: String?, val message: String) : DeleteSessionResult()
}

@Serializable
private data class ApplicationResponse(val active: Boolean? = null)

@Serializable
private data class StartAuthResponse(
    val url: String? = null,
    @SerialName("authorization_id")
    val authorizationId: String? = null,
    @SerialName("psu_id_hash")
    val psuIdHash: String? = null,
)

@Serializable
private data class AuthorizeSessionResponse(
    @SerialName("session_id")
    val sessionId: String? = null,
    val accounts: List<AccountResource> = emptyList(),
    val aspsp: Aspssp? = null,
    @SerialName("psu_type")
    val psuType: String? = null,
    val access: Access? = null,
)

/**
 * Enable Banking error response body — `{"code": <int>, "error": <ErrorCode>, "detail": <string>}`.
 * `code` mirrors the HTTP status; `error` is a documented enum value (e.g. EXPIRED_SESSION,
 * ASPSP_ERROR, ASPSP_RATE_LIMIT_EXCEEDED); `detail` is human-readable. Parsed best-effort from
 * non-200 responses; a parse failure must never mask the original error.
 */
@Serializable
private data class EbErrorBody(
    val code: Int? = null,
    val error: String? = null,
    val detail: String? = null,
)

/**
 * Builds the per-request JWT auth plugin capturing the credential provider via closure.
 * Uses the no-config `createClientPlugin(name) { ... }` overload so the provider is
 * referenced from the enclosing scope (no `pluginConfig` indirection needed).
 */
private fun ebAuthPlugin(credentialProvider: EnableBankingCredentialProvider) =
    createClientPlugin("EnableBankingAuth") {
        onRequest { request, _ ->
            when (val credentials = credentialProvider.credentials()) {
                is CredentialResult.Configured -> {
                    val jwt = JwtSigner(credentials.applicationId, credentials.privateKey).sign()
                    request.headers.append("Authorization", "Bearer $jwt")
                }
                is CredentialResult.NotConfigured -> {
                    throw IllegalStateException("Enable Banking credentials not configured")
                }
            }
        }
    }

/**
 * Safety cap on the continuation-key page walk in [getTransactions]. At EB's
 * page sizes this is far beyond any real account history, so a productive
 * fetch never reaches it; a stuck/non-null key (a buggy or hostile API) fails
 * the fetch with the client's existing error pattern instead of looping
 * forever and holding the sync engine's run mutex indefinitely.
 */
private const val MAX_TRANSACTION_PAGES = 100

open class EnableBankingClient(
    private val credentialProvider: EnableBankingCredentialProvider,
    engine: HttpClientEngine? = null,
) {
    /**
     * @param engine Optional engine override for tests (MockEngine injection seam,
     *   same pattern as [EnableBankingControlPlaneClient]'s client parameter).
     *   Null in production → CIO.
     */
    val client: HttpClient = HttpClient(engine ?: CIO.create()) {
        install(ebAuthPlugin(credentialProvider))
    }

    /**
     * Tolerant JSON parser — matches the control-plane client's configuration.
     * The Enable Banking `/application` response includes fields beyond `active`
     * (e.g. `name`, `environment`), so `ignoreUnknownKeys` is required.
     */
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Best-effort parse of a non-200 Enable Banking error body into `(errorCode, message)`.
     * On success: `errorCode` = the `error` field, `message` = the `detail` field (falling
     * back to the raw body, then the status text). On parse failure: `errorCode` = null and
     * `message` = the raw body (truncated if huge) or the status text — the parse failure
     * NEVER masks the original error.
     */
    private fun parseErrorBody(body: String, statusText: String): Pair<String?, String> {
        val parsed = try {
            json.decodeFromString<EbErrorBody>(body)
        } catch (_: Exception) {
            null
        }
        if (parsed != null) {
            val message = parsed.detail?.takeIf { it.isNotBlank() }
                ?: body.takeIf { it.isNotBlank() }
                ?: statusText
            return parsed.error to message
        }
        val fallback = body.takeIf { it.isNotBlank() } ?: statusText
        return null to fallback.truncateForError()
    }

    /** Truncates a raw error body to a sane length so huge payloads don't bloat logs/DB. */
    private fun String.truncateForError(maxLength: Int = 2_000): String =
        if (length <= maxLength) this else take(maxLength) + "… (truncated)"

    open suspend fun verifyApplication(): ApplicationVerificationResult {
        return try {
            val response = client.get("https://api.enablebanking.com/application")
            when {
                response.status.isSuccess() -> {
                    val body = response.bodyAsText()
                    val appResponse = json.decodeFromString<ApplicationResponse>(body)
                    ApplicationVerificationResult.Success(active = appResponse.active ?: false)
                }
                response.status.value == 401 || response.status.value == 403 -> {
                    ApplicationVerificationResult.InvalidCredentials
                }
                else -> {
                    ApplicationVerificationResult.Error(
                        statusCode = response.status.value,
                        message = response.bodyAsText(),
                    )
                }
            }
        } catch (e: Exception) {
            ApplicationVerificationResult.Error(
                statusCode = null,
                message = e.message ?: "Unknown error",
            )
        }
    }

    /**
     * Lists all ASPSPs (banks) from the data-plane API — `GET /aspsps` with
     * **no query parameters** (no server-side filtering; the SPA filters
     * client-side). RS256 JWT auth via the installed plugin.
     */
    open suspend fun getAspsps(): AspsspListResult {
        return try {
            val response = client.get("https://api.enablebanking.com/aspsps")
            val body = response.bodyAsText()
            if (response.status.isSuccess()) {
                val wrapper = json.decodeFromString<AspspsResponse>(body)
                AspsspListResult.Ok(wrapper.aspsps)
            } else {
                val (errorCode, message) = parseErrorBody(body, response.status.description)
                AspsspListResult.Error(response.status.value, errorCode, message)
            }
        } catch (e: Exception) {
            AspsspListResult.Error(statusCode = null, errorCode = null, message = e.message ?: "Unknown error")
        }
    }

    /**
     * Initiates the PSU authorization flow — `POST /auth`. Returns the bank
     * redirect `url`, `authorization_id` and `psu_id_hash`. RS256 JWT auth.
     */
    open suspend fun startAuth(
        aspspName: String,
        aspspCountry: String,
        psuType: String,
        access: Access,
        state: String,
        redirectUrl: String,
    ): StartAuthResult {
        return try {
            val response = client.post("https://api.enablebanking.com/auth") {
                contentType(ContentType.Application.Json)
                setBody(buildStartAuthBody(aspspName, aspspCountry, psuType, access, state, redirectUrl))
            }
            val body = response.bodyAsText()
            if (response.status.isSuccess()) {
                val parsed = json.decodeFromString<StartAuthResponse>(body)
                if (parsed.url != null && parsed.authorizationId != null && parsed.psuIdHash != null) {
                    StartAuthResult.Ok(
                        url = parsed.url,
                        authorizationId = parsed.authorizationId,
                        psuIdHash = parsed.psuIdHash,
                    )
                } else {
                    StartAuthResult.Error(
                        statusCode = response.status.value,
                        errorCode = null,
                        message = "Response missing url, authorization_id or psu_id_hash",
                    )
                }
            } else {
                val (errorCode, message) = parseErrorBody(body, response.status.description)
                StartAuthResult.Error(response.status.value, errorCode, message)
            }
        } catch (e: Exception) {
            StartAuthResult.Error(statusCode = null, errorCode = null, message = e.message ?: "Unknown error")
        }
    }

    /**
     * Exchanges the authorization `code` from the bank redirect for a session —
     * `POST /sessions` with `{ "code": <code> }`. A 200 response is the sole
     * success indicator (the EB response has no `status` field). RS256 JWT auth.
     */
    open suspend fun authorizeSession(code: String): AuthorizeSessionResult {
        return try {
            val response = client.post("https://api.enablebanking.com/sessions") {
                contentType(ContentType.Application.Json)
                setBody("""{"code":${Json.encodeToString(code)}}""")
            }
            val body = response.bodyAsText()
            if (response.status.isSuccess()) {
                val parsed = json.decodeFromString<AuthorizeSessionResponse>(body)
                if (parsed.sessionId != null) {
                    AuthorizeSessionResult.Ok(
                        sessionId = parsed.sessionId,
                        accounts = parsed.accounts,
                        aspsp = parsed.aspsp,
                        psuType = parsed.psuType,
                        access = parsed.access,
                    )
                } else {
                    AuthorizeSessionResult.Error(
                        statusCode = response.status.value,
                        errorCode = null,
                        message = "Response missing session_id",
                    )
                }
            } else {
                val (errorCode, message) = parseErrorBody(body, response.status.description)
                AuthorizeSessionResult.Error(response.status.value, errorCode, message)
            }
        } catch (e: Exception) {
            AuthorizeSessionResult.Error(statusCode = null, errorCode = null, message = e.message ?: "Unknown error")
        }
    }

    /**
     * Fetches the balances for one account — `GET /accounts/{accountUid}/balances`.
     * RS256 JWT auth via the installed plugin. When [psuHeaders] is provided
     * (user-triggered sync), the request carries `Psu-Ip-Address` and/or
     * `Psu-User-Agent` headers derived from a real user HTTP request; when
     * absent (background sync), no PSU headers are sent. The full balance
     * list is returned — booked-balance preference selection lives in the
     * sync engine, not here.
     */
    open suspend fun getBalances(
        accountUid: String,
        psuHeaders: PsuHeaders? = null,
    ): BalancesResult {
        return try {
            val response = client.get("https://api.enablebanking.com/accounts/$accountUid/balances") {
                psuHeaders?.ipAddress?.let { headers.append("Psu-Ip-Address", it) }
                psuHeaders?.userAgent?.let { headers.append("Psu-User-Agent", it) }
            }
            val body = response.bodyAsText()
            if (response.status.isSuccess()) {
                val parsed = json.decodeFromString<BalancesResponse>(body)
                BalancesResult.Ok(parsed.balances)
            } else {
                val (errorCode, message) = parseErrorBody(body, response.status.description)
                BalancesResult.Error(response.status.value, errorCode, message)
            }
        } catch (e: Exception) {
            BalancesResult.Error(statusCode = null, errorCode = null, message = e.message ?: "Unknown error")
        }
    }

    /**
     * Fetches an account's transactions — `GET /accounts/{accountUid}/transactions`
     * — walking every continuation page and returning the accumulated entries.
     *
     * Query parameters (all optional; only non-null values are sent):
     *  - [dateFrom] / [dateTo] — inclusive UTC dates (`YYYY-MM-DD`). [dateTo] is
     *    only ever sent together with [dateFrom] (the API rejects
     *    `DATE_TO_WITHOUT_DATE_FROM`); a [dateTo] without [dateFrom] is dropped.
     *  - [transactionStatus] — single-status filter: `BOOK`, `CNCL`, `HOLD`,
     *    `OTHR`, `PDNG`, `RJCT` or `SCHD`.
     *  - [strategy] — `default` or `longest` (EB's fetch strategy).
     *
     * PSU-headers mirror [getBalances] exactly: when [psuHeaders] is present the
     * `Psu-Ip-Address`/`Psu-User-Agent` pair is sent (individually omitted only
     * when its value is null); without a PSU context no PSU headers are sent.
     * The extended EB header set is deliberately not sent.
     *
     * Pagination: while the response carries a non-null `continuation_key`, the
     * request is re-issued with the identical date/status/strategy parameters
     * plus the returned key, until a null key terminates the walk. An empty
     * page with a non-null key still continues. The walk is bounded by
     * [MAX_TRANSACTION_PAGES]: a key that stays non-null beyond the cap fails
     * the fetch with [TransactionsResult.Error] rather than looping forever
     * (a stuck key would otherwise hold the sync engine's run mutex).
     *
     * Errors map through the established sealed-result pattern; the
     * transactions-specific codes (`WRONG_TRANSACTIONS_PERIOD`,
     * `DATE_TO_WITHOUT_DATE_FROM`, `DATE_FROM_IN_FUTURE`, `WRONG_DATE_INTERVAL`,
     * `WRONG_CONTINUATION_KEY`) surface verbatim as
     * [TransactionsResult.Error.errorCode]. A failure on any page fails the
     * whole fetch (no partial result is returned).
     *
     * The client does NOT sort, deduplicate or interpret the transactions.
     */
    open suspend fun getTransactions(
        accountUid: String,
        dateFrom: String? = null,
        dateTo: String? = null,
        transactionStatus: String? = null,
        strategy: String? = null,
        psuHeaders: PsuHeaders? = null,
    ): TransactionsResult {
        return try {
            val accumulated = mutableListOf<TransactionResource>()
            var continuationKey: String? = null
            var pagesFetched = 0
            do {
                // Guard BEFORE issuing the next request: a key that is still
                // non-null after MAX_TRANSACTION_PAGES pages means the API is
                // not terminating the walk. Fail with the established error
                // shape instead of looping (and holding the run mutex) forever.
                if (pagesFetched >= MAX_TRANSACTION_PAGES) {
                    return TransactionsResult.Error(
                        statusCode = null,
                        errorCode = null,
                        message = "Transactions pagination exceeded the $MAX_TRANSACTION_PAGES-page safety cap " +
                            "for account $accountUid (continuation key still present)",
                    )
                }
                pagesFetched++
                val response = client.get("https://api.enablebanking.com/accounts/$accountUid/transactions") {
                    dateFrom?.let { parameter("date_from", it) }
                    // date_to without date_from is rejected by the API — never send it.
                    if (dateFrom != null) dateTo?.let { parameter("date_to", it) }
                    transactionStatus?.let { parameter("transaction_status", it) }
                    strategy?.let { parameter("strategy", it) }
                    continuationKey?.let { parameter("continuation_key", it) }
                    psuHeaders?.ipAddress?.let { headers.append("Psu-Ip-Address", it) }
                    psuHeaders?.userAgent?.let { headers.append("Psu-User-Agent", it) }
                }
                val body = response.bodyAsText()
                if (!response.status.isSuccess()) {
                    val (errorCode, message) = parseErrorBody(body, response.status.description)
                    return TransactionsResult.Error(response.status.value, errorCode, message)
                }
                val parsed = json.decodeFromString<TransactionsResponse>(body)
                accumulated += parsed.transactions
                continuationKey = parsed.continuationKey
            } while (continuationKey != null)
            TransactionsResult.Ok(accumulated)
        } catch (e: Exception) {
            TransactionsResult.Error(statusCode = null, errorCode = null, message = e.message ?: "Unknown error")
        }
    }

    /**
     * Fetches the current session status — `GET /sessions/{sessionId}`. RS256
     * JWT auth. Returns the session `status`, the consent expiry
     * (`access.valid_until`, authoritative — never recomputed locally), and
     * the session's account uids. Called once per session at the start of
     * each sync run; errors are non-fatal for the run.
     */
    open suspend fun getSession(sessionId: String): SessionResult {
        return try {
            val response = client.get("https://api.enablebanking.com/sessions/$sessionId")
            val body = response.bodyAsText()
            if (response.status.isSuccess()) {
                val parsed = json.decodeFromString<SessionResponse>(body)
                SessionResult.Ok(
                    status = parsed.status,
                    validUntil = parsed.access?.validUntil,
                    accountUids = parsed.accounts,
                )
            } else {
                val (errorCode, message) = parseErrorBody(body, response.status.description)
                SessionResult.Error(response.status.value, errorCode, message)
            }
        } catch (e: Exception) {
            SessionResult.Error(statusCode = null, errorCode = null, message = e.message ?: "Unknown error")
        }
    }

    /**
     * Deletes an EB session — `DELETE /sessions/{sessionId}`. RS256 JWT auth
     * via the installed plugin. Best-effort: 200 → the session is gone; 404 →
     * already gone (both [DeleteSessionResult.Ok]). Network errors and 5xx
     * surface as an honest [DeleteSessionResult.Error]. No retry.
     */
    open suspend fun deleteSession(sessionId: String): DeleteSessionResult {
        return try {
            val response = client.delete("https://api.enablebanking.com/sessions/$sessionId")
            val body = response.bodyAsText()
            when {
                response.status.isSuccess() || response.status.value == 404 -> DeleteSessionResult.Ok
                else -> {
                    val (errorCode, message) = parseErrorBody(body, response.status.description)
                    DeleteSessionResult.Error(response.status.value, errorCode, message)
                }
            }
        } catch (e: Exception) {
            DeleteSessionResult.Error(statusCode = null, errorCode = null, message = e.message ?: "Unknown error")
        }
    }

    /**
     * Encoder for outbound request bodies — `encodeDefaults = true` so the
     * default-valued `Access.balances`/`Access.transactions` (true) ARE written
     * to the wire: the EB `/auth` API expects the access scope explicitly.
     */
    private val jsonOut = Json { encodeDefaults = true }

    /**
     * Builds the `POST /auth` JSON body via string interpolation (matches the
     * hand-rolled JSON style used elsewhere; [Access] is serialized via [jsonOut]
     * to keep snake_case field names and include default-valued scope fields).
     */
    private fun buildStartAuthBody(
        aspspName: String,
        aspspCountry: String,
        psuType: String,
        access: Access,
        state: String,
        redirectUrl: String,
    ): String {
        val accessJson = jsonOut.encodeToString(Access.serializer(), access)
        return """{"access":$accessJson,"aspsp":{"name":${Json.encodeToString(aspspName)},"country":${Json.encodeToString(aspspCountry)}},"state":${Json.encodeToString(state)},"redirect_url":${Json.encodeToString(redirectUrl)},"psu_type":${Json.encodeToString(psuType)}}"""
    }

    open fun close() {
        client.close()
    }
}
