# enable-banking-client Delta

## ADDED Requirements

### Requirement: Enable Banking data-plane transaction fetching

The client SHALL fetch transactions from `GET /accounts/{account_id}/transactions` (account_id = the session-scoped account uid), mirroring the balance fetch's authentication, error-body parsing (`code`/`error`/`detail` → `errorCode`, keyed on code not HTTP status), and sealed-result pattern. The fetch SHALL accept optional query parameters: `date_from` and `date_to` (UTC dates, both inclusive), `transaction_status` (a single-status filter from `BOOK`, `CNCL`, `HOLD`, `OTHR`, `PDNG`, `RJCT`, `SCHD`), `strategy` (`default` | `longest`), and `continuation_key`. `date_to` SHALL NOT be sent without `date_from` (the API rejects `DATE_TO_WITHOUT_DATE_FROM`).

The PSU-header policy SHALL mirror the balance fetch exactly: `Psu-Ip-Address` and `Psu-User-Agent` are sent when a PSU context exists, and none are sent otherwise (the all-or-none rule applies — a partial set is an error to send; the null-member omission fallback of the established balance-side requirement applies identically here: a PSU context whose IP derivation fails carries a null IP address, and the header set omits that member rather than erroring — the fetch proceeds with the headers it can send, per the balance fetch's identical fallback; pinned by PsuHeadersTest's null-member application case). Enable Banking's transactions endpoint accepts an extended optional header set (`Psu-Referer`, `Psu-Accept`, `Psu-Accept-Charset`, `Psu-Accept-Encoding`, `Psu-Accept-Language`, `Psu-Geo-Location`); the client SHALL NOT send the extended headers in this change (the PSU context carries IP + User-Agent only, matching the established requirement's "required" set — no header values are invented), and extending the context to feed them is a future change's decision, not this one's.

The response SHALL be parsed into a transaction list plus an optional continuation key: while the response's `continuation_key` is non-null, the client SHALL re-issue the request with the same `date_from`/`date_to`/`transaction_status`/`strategy` parameters and the returned key, accumulating transactions, until a null key is returned. An empty transaction list with a non-null continuation key SHALL continue paging (empty pages still paginate). The continuation key SHALL be treated as valid only within the current session.

Each parsed transaction SHALL capture: `status`, `transaction_amount` (currency + signed amount string), `credit_debit_indicator` (`CRDT`/`DBIT`), and all optional fields the persistence layer stores (see the `transaction-history` capability): `entry_reference` (nullable), `booking_date`/`value_date`/`transaction_date` (nullable dates), `creditor`/`debtor` name, `creditor_account`/`debtor_account` IBAN, `remittance_information` (an array of strings, stored in full), `balance_after_transaction` (nullable amount — persisted for the running-balance anchors where a bank provides it), `bank_transaction_code` (nullable), `merchant_category_code` (nullable — ISO 18245), `reference_number` and `reference_number_schema` (nullable — the structured payment reference, e.g. ISO 11649 RF references and SEPA mandate references), `exchange_rate` (nullable), `note` (nullable free text), and `creditor_account`/`debtor_account` `other{identification, scheme_name}` (nullable — the non-IBAN account identifier; the reliable counterparty account identity for accounts where IBANs cannot identify the account). Unknown fields SHALL be ignored (tolerant parsing, per the established client convention). The exact sign/indicator reconciliation convention SHALL be resolved empirically against the sandbox and recorded in the design document before implementation.

The fetch errors SHALL map through the existing vocabulary, additionally recognizing the transactions-specific codes: `WRONG_TRANSACTIONS_PERIOD`, `DATE_TO_WITHOUT_DATE_FROM`, `DATE_FROM_IN_FUTURE`, `WRONG_DATE_INTERVAL`, `WRONG_CONTINUATION_KEY`.

The strategy semantics SHALL be: `longest` — ignore `date_to`, use `date_from` as a search suggestion, never fail with `WRONG_TRANSACTIONS_PERIOD`, and possibly consume extra ASPSP calls (reserved for the PSU'd initial import); `default` — meaningful date defaults, `WRONG_TRANSACTIONS_PERIOD` possible when the requested period is unavailable. The client SHALL NOT sort, deduplicate, or otherwise interpret transactions — ordering is unspecified by the API and interpretation belongs to the sync engine.

#### Scenario: Continuation-key pagination completes through empty pages

- **WHEN** the client fetches an account's transactions and a page returns an empty `transactions` list with a non-null `continuation_key`
- **THEN** the client re-requests with the continuation key and unchanged other parameters, and only stops when a null continuation key is returned

#### Scenario: PSU headers on the transactions fetch follow the balance-fetch policy

- **WHEN** a transaction fetch runs with a PSU context present
- **THEN** `Psu-Ip-Address` and `Psu-User-Agent` are sent; without a PSU context no headers are sent, and a fetch with a partial header set never occurs (the caller supplies the two-header set or none)
