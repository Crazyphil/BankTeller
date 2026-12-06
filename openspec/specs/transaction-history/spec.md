# transaction-history Specification

## Purpose

Serves the user's stored transaction history: the windowed, filterable transactions API behind the Transactions tab, the pending/scheduled row lifecycle that keeps provisional entries honest across syncs, and the full-history import at connection time.

## Requirements

### Requirement: Windowed transactions API

The system SHALL expose `GET /api/transactions`, an authenticated endpoint whose primary stream returns transaction rows in reverse-chronological order keyed on `booking_date` (booked rows and **past-dated pending rows**, per the pending-transaction-overlay requirement), windowed by cursor (default window ~50 rows; the response carries a `next_cursor` when more matching rows exist, null at the end). The stored status vocabulary is the full Enable Banking set (`BOOK`, `PDNG`, `CNCL`, `HOLD`, `OTHR`, `RJCT`, `SCHD`), with a defined serving rule per class: `BOOK` and `PDNG` are served as specified (booked stream and overlay); `SCHD` is served in the future-zone payload (per the timeline's future zone); `CNCL`, `HOLD`, `RJCT`, and `OTHR` are **stored but not served** by default (they are neither settled history nor actionable future — the `status` filter's vocabulary remains `all` | `booked` | `pending` in this change; surfacing the excluded classes is a future filter extension on the additive contract). The endpoint SHALL accept filters: account ids (multi-select — an explicitly EMPTY account selection selects NO rows, distinct from the parameter's absence which selects all accounts: the client signals the empty selection explicitly and the server SHALL NOT reinterpret it as "all"; user ruling, post-implementation — a "0 accounts" pill over an unfiltered list is a contradiction), bank scoping via the account selection, a date range (`date_from`/`date_to`), a status filter (`all` | `booked` | `pending`), and a free-text search term implementing the **visible-text search rule** (per the `transaction-overview` capability's pinned filter deck requirement): the term (case-insensitive contains) matches a row when it matches the DISPLAYED HEADLINE computed with the UI's fallback chain (counterparty name → IBAN → first payment-reference line → the literal "Transaction"), the payment-reference excerpt, the row's account name (visible in the subline), the counterparty IBAN, or the amount via a normalized numeric compare (UI-layer input parsing — comma vs dot decimals — feeds the normalized compare; the filter contract SHALL be additive: future filters — tags, automation references — join as new parameters without restructuring existing ones). The response envelope SHALL carry: the rows, the `next_cursor`, the total matching count (the figure the screen's metadata line and the end-of-stream stamp display), and the applied filter metadata (the effective accounts/date/status/search values the server acted on).

The endpoint SHALL additionally expose the future zone as a separate payload (a `zone=upcoming` request parameter or equivalent), and SHALL attach the same zone object (`future_zone`, with identical filter semantics) to every cursor-less first-page primary-stream response: all future-dated pending and scheduled (`SCHD`) rows in their dated order, plus all undated pending and scheduled rows (these cannot key into the `booking_date` cursor and are returned as a single complete set — the future zone is small enough to never need windowing). The future-zone payload SHALL apply the same filters as the primary stream (account selection, date range, free-text search — narrowed to the zone's rows); a `status=booked` filter yields an empty future zone by definition (the zone contains only pending and scheduled rows). **Undated zone rows never ride under a date filter** (user ruling, fourth review round): an undated pending/scheduled entry has NO date at all and qualifies for NO date range — a zone request carrying `date_from` and/or `date_to` returns an EMPTY undated set (the header count and the rendered rows tell the same story), while the dated set stays bounded by the range. **A pending filter keeps the zone complete** (user ruling, fourth review round): the UI renders every zone row (PDNG and SCHD alike) with its Pending pill, so `status=pending` selects the zone's COMPLETE set — the zone narrows by status only via booked; the primary stream keeps its PDNG-only narrowing. Each row SHALL include: the account's display name, the bank's name and identity keys, the entry's status, amount (+ explicit sign), currency, the parsed remittance excerpt, the counterparty name or fallback (the UI renders it under the dynamic "Sender"/"Receiver" role labels per the `transaction-overview` capability's list-item requirement — the API ships the raw field, the role is derived from the sign), the counterparty/debtor account IBAN (FULL, unmasked — user ruling, post-implementation: this is a single-user self-hosted panel rendering the user's own counterparties; masking protects nobody and costs information. Dashboard cards keep their masked-IBAN sublines — there the masking is a subline-density choice, not a privacy one), `booking_date`/`value_date`/`transaction_date` where present, `balance_after_transaction` where present, the "Local copy" flag for kept-as-local-copy accounts, and a promotion detail object on rows promoted from pending: `{"from_status": "PDNG", "previous_amount": "…"}` (the previous amount present when it differed — the promotion detail the design's D4 comparison records; a permanent row fact, never cleared by later updates — "this row was promoted from pending, at amount X" is history the row's current status does not carry; the client parses the object, not a boolean). The bank reference fields (`entry_reference`, `bank_transaction_code`) stay in storage for identity/matching and the future automation engine but are NOT part of the API row payload (no user meaning — per the list-item requirement's copy rules, they never render). The extended capture fields (`merchant_category_code`, `reference_number` + `reference_number_schema`, `exchange_rate`, `note`, and the counterparty `other` account identification) are likewise stored for the future automation engine (per the design's record-everything capture policy) and are NOT part of the API row payload — they join the bank reference fields in the technical-fields class, additive to the payload later if a feature ever needs them. The endpoint SHALL sort server-side and SHALL NOT rely on sync arrival order. The envelope's total matching count refers to the primary stream's matching rows only (the future zone's size is carried by the zone payload itself — the metadata line and the end-of-stream stamp display the stream count).

#### Scenario: Windowed fetch with cursor

- **WHEN** the SPA requests the first window with no filters
- **THEN** the newest ~50 rows (booked and past-dated pending, by `booking_date`) across all live accounts are returned with a `next_cursor`; requesting it returns the next older window

#### Scenario: Free-text search across fields

- **WHEN** the SPA requests rows matching the term "REWE"
- **THEN** rows whose displayed headline (fallback chain), payment reference, account name, or IBAN contain the term are returned, windowed identically, and the response's filter metadata reflects the applied search

#### Scenario: The synthetic headline is findable

- **WHEN** a row's displayed headline is the synthetic literal "Transaction" (all chain inputs absent) and the user searches "Transaction"
- **THEN** the row is returned — the search matches what the user sees, never only the stored fields

#### Scenario: An explicitly empty account filter selects nothing

- **WHEN** the client sends the account filter with an explicitly empty selection
- **THEN** the endpoint returns zero rows (with the ordinary envelope: no cursor, total count 0) — never all accounts' rows; the absent parameter remains the all-accounts request

#### Scenario: Future zone is a separate payload

- **WHEN** the SPA requests the upcoming zone
- **THEN** future-dated pending and scheduled rows return in dated order, with undated pending and scheduled rows as a complete set; these rows never appear in the windowed `booking_date` stream

#### Scenario: A date-filtered zone request returns no undated rows

- **WHEN** the zone is requested (dedicated `zone=upcoming` request or first-page embedded zone) with `date_from` and/or `date_to` active
- **THEN** the undated set is empty (an undated entry qualifies for no date range) and the dated set stays bounded by the range — the header count and the rendered rows tell the same story

#### Scenario: A pending filter keeps the zone complete

- **WHEN** the zone is requested with `status=pending`
- **THEN** the zone's complete set returns — dated and undated, PDNG and scheduled (`SCHD`) alike — while the primary stream narrows to its past-dated PDNG rows; `status=booked` still empties the zone by definition

### Requirement: Initial transaction import at connection time

The full-history transaction hoover (`strategy=longest`, PSU headers, all continuation pages) SHALL run within the wizard's initial import (per the `onboarding` capability's wizard initial-import step requirement) — immediately after authorization, never deferred. The import is engine-scoped, completes server-side regardless of client disconnects, and its outcome joins the import step's partial-failure/retry presentation.

#### Scenario: Hoover runs at connection time

- **WHEN** a bank authorization completes and the wizard's import step runs
- **THEN** the transaction hoover executes with `strategy=longest` and PSU headers in the same engine-scoped run as the balance import, and completes server-side even if the SPA disconnects

### Requirement: Ongoing transaction sync

Outside the initial import, transactions sync within the existing run structure (per the `balance-sync` capability's "Transaction fetching in sync runs" requirement): every run SHALL fetch transactions per account with the `booking_date` watermark, and no feature SHALL depend on manual sync for transaction freshness (workflows will run off the background scheduler's data — this change only establishes the data path).

#### Scenario: Background run fetches transactions

- **WHEN** a background sync run executes for a session with fetchable accounts
- **THEN** each account's transactions are fetched with the account's watermark and upserted; a run that fails leaves the watermark unchanged for the next run

### Requirement: Pending transaction overlay

Pending (`PDNG`) rows SHALL be stored and served as provisional entries, and the API's serving contract distinguishes past-dated from future-dated/undated rows: past-dated pending (a `booking_date` earlier than the request day) participates in the default window stream exactly like a booked row (it is a provisional view of a past movement — card authorizations legitimately linger for days); future-dated and undated pending rows are served as a separate future-zone payload (the client requests the future zone explicitly; it is never mixed into the booked window stream — a `booking_date`-keyed cursor cannot express "above today" or "no date at all"). Pending rows are never counted as booked history and never factored into the running-balance projection. A pending row's fields SHALL update in place across syncs (its amount may change), and it SHALL be removed only under the removal rule: on booked arrival (its counterpart replaces it) or on persistent absence — a pending entry absent from **two consecutive** sync runs is removed; absence from a single run never removes (a transient API gap must not delete a row a later fetch still returns). The promotion (pending → booked) SHALL be recorded on the row as a state change for the future automation engine ("transaction was promoted" is a legitimate automation trigger), generated by sync-time comparison — no state-history table (Enable Banking documents no post-booking revision; this is an accepted assumption recorded in this change's design.md).

#### Scenario: Amount change updates in place

- **WHEN** a sync returns a pending entry whose amount changed since the previous run
- **THEN** the stored pending row's amount is updated (no second pending row) and the change is not treated as a promotion

#### Scenario: Single-run absence does not remove

- **WHEN** a sync run does not return a pending entry the account holds, and the next run returns it again
- **THEN** the pending row survives the gap; only absence across two consecutive runs removes it

### Requirement: Local-copy transaction freeze

Transactions of kept-as-local-copy accounts SHALL be frozen: never re-fetched, never updated, visible read-only. They remain excluded from the default working set of the Transactions screen (the account picker's "Local copies" group is unchecked by default, per the `transaction-overview` capability's pinned filter deck requirement) and — pre-stating the future contract — no automation will ever execute against them or against accounts whose connection is out of order (the same exclusion class the user has ruled for automation generally).

#### Scenario: Frozen rows survive a re-authorization untouched

- **WHEN** a same-bank re-authorization keeps an account as a local copy and a later sync run executes
- **THEN** the local-copy account's transaction rows are neither fetched nor modified, and remain renderable read-only with the "Local copy" flag

### Requirement: Transaction data join to accounts and banks

Every transaction row SHALL join to its account row and (transitively) its bank — the account reference surviving the re-authorization merge (data continuity is row-identity continuity, per the `database` capability). The join carries the presentation discriminators the UI needs (account name, bank name, local-copy flag) without a second fetch.

#### Scenario: Rows carry their presentation discriminators

- **WHEN** the transactions API returns a row
- **THEN** the row names its account (display name or fallback), its bank, and — for a kept-as-local-copy account — the local-copy flag, with no additional request required to render the list item
