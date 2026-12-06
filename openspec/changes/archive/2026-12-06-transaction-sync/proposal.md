# Proposal

## Why

BankTeller can retrieve and display balances, but its raw material — transactions — is neither synced nor shown. The vision's flagship automations ("when salary arrives…") are transaction-triggered, and the user-facing surface for wrangling that raw data is the foundation all future automation work (tagging, grouping, rule references) builds on. Balances alone cannot carry this: the next feature toward the vision is transaction sync **and** its visible home in the UI — a synchronized-but-invisible feature would be undetectable to the user by design.

## What Changes

- **Enable Banking client**: `GET /accounts/{uid}/transactions` fetch with continuation-key pagination, `strategy` parameter support (`longest` for initial import, `default` for ongoing syncs), PSU-header policy mirroring the balances fetch, and error-code-keyed failure handling (same sealed-result pattern as balances).
- **Initial transaction import**: full-history hoover (`strategy=longest`, PSU'd, immediate) rides the existing wizard import step — the full-history window is ~1 hour after consent; a delayed or background import loses the >90-day history permanently.
- **Sync engine extension**: every existing run (login, manual, background, initial) fetches transactions per account in addition to balances (`strategy=default`, `date_from` watermark on `booking_date`, all continuation pages followed including empty ones). Response ordering from EB is unspecified — the engine sorts locally and never relies on arrival order.
- **Transaction persistence**: booked transactions as durable rows keyed on `(identification_hash, entry_reference)` with a fallback identity for NULL/duplicate entry references (EB documents both occur); pending (`PDNG`) transactions as a provisional overlay, never factored into balance projections; promotion to booked detected by sync-time row comparison (no state-history table — EB documents no post-booking revision; recorded as accepted assumption); `transaction_id` never used as identity (documented as unstable). Record-everything capture policy (design D9): `merchant_category_code`, `reference_number`/`reference_number_schema`, `exchange_rate`, `note`, and the non-IBAN counterparty account identifier are persisted for the future automation engine — storage-only, not in the API payload or UI.
- **Kept-as-local-copy accounts**: transactions frozen (never re-fetched), hidden from the default list, and excluded from automation execution later — same exclusion class as broken connections.
- **Transactions API**: windowed (cursor-based, ~50 per window), server-side filterable by account(s), bank, date range, and free-text search (counterparty, remittance, IBAN, amount); additive filter contract for future tag/automation filters.
- **Transactions tab (new UI surface)**: third tab-bar entry (`ReceiptLong` icon, between Dashboard and Settings); today-anchored timeline (booked history below, provisional future zone above, undated pending at the very top); in-list upcoming horizon divider; pinned filter deck; dense two-line ledger rows with tabular mono amounts (emerald credits, plain debits — never danger red); running balance in date section headers (client-computed backward projection, booked rows only, per-currency stacked, suppressed under search/closed date ranges unless the bank supplied `balance_after_transaction`, honest cutoff at the hoover boundary); bidirectional "Today" floating pill; end-of-stream ledger stamp; full state matrix (empty, importing, no-filter-results, per-bank degradation, local-copy, pending, in-flight).
- **Design-language amendments**: eleven new patterns (see design.md §"Design language additions" and D10) — debit color invariant, pinned filter deck, pending badge vocabulary, end-of-stream stamp, running-balance computability boundary, local-copy projection handling, upcoming horizon divider, jump-to-today pill, wait-pattern boundary rule (two-tier), tooltip justification principle, in-button wait with the SANDBOX catalog gating policy.
- **Sequencing**: database foreign-key enforcement is already active in the main database spec and the running `DatabaseFactory` (no in-flight dependency — the `enable-db-foreign-keys` work landed and was archived before this change was proposed); this change's schema work builds on enforced constraints.

## Capabilities

### New Capabilities

- `transaction-history`: the transaction data capability — EB transactions fetch, persistence with identity/dedup/promotion semantics, initial import, ongoing sync, and the windowed/filterable transactions API serving the SPA.
- `transaction-overview`: the post-login Transactions screen — the today-anchored timeline, running balance headers, filter deck, ledger rows, upcoming divider, and its state matrix (naming mirrors `account-overview`).

### Modified Capabilities

- `app-navigation`: the tab bar gains the Transactions entry (fixed entry list grows from two to three); navigation stays enum-based.
- `bank-connection-management`: kept-as-local-copy accounts gain frozen transaction rows; the remove-connection cleanup transaction gains the deletion of the connection's transactions (per the existing "everything derived from this connection" contract); the local-copy deletion transaction likewise extends to transaction rows.
- `database`: new `transactions` table with its migration, identity keys, the outcome-kind extension and per-account watermark, and the removal-transaction extensions.
- `enable-banking-client`: the transactions endpoint (path, parameters, continuation-key protocol, PSU-header set, transaction payload parsing, error codes).
- `balance-sync`: the sync runner extends to per-account transaction fetches within the existing run/triggers/log structure; per-account outcomes apply to transaction fetches; the rate-limit skip covers the new fetch class.
- `onboarding`: the wizard's import step hoovers transactions alongside balances (same step, same signal, same "Continue to dashboard" path); the auth-progress step gains SANDBOX catalog gating (the credentials-popup race fix: gate the forward button's enablement on the sandbox bank resolving) with the in-button wait as the single feedback mechanism (the disabled button prepends the inline spinner inside its content, keeping height and shape with a transient 24dp width growth while waiting) and the catalog-failure card with the docs-link manual path, per design D10.

The new `transaction-history` capability references the `sync-error-presentation` vocabulary and `design-system-theme`/`spa-shell` component contracts as-is — the eleven design-language amendments (eight from the exploration's UI design, three from the post-implementation AuthProgress amendment) are captured in design.md and land as DESIGN-LANGUAGE.md edits in tasks, not as spec deltas to those capabilities (no requirement of theirs changes). The dashboard (`account-overview`) is deliberately untouched.

## Impact

- **Code**: `:core` SQLDelight schema + queries; `:server` EB client (transactions fetch), sync engine (transaction fetch per account, watermark, promotion compare), new transactions routes; `:app:web` new TransactionsScreen, AppTabBar third entry, new UI components (filter deck, ledger rows, section headers with running balance, upcoming divider, today pill, detail drawer).
- **APIs**: new `GET /api/transactions` (windowed, filtered); no changes to existing endpoint contracts except the wizard import trigger (transactions join the existing initial-import flow).
- **Dependencies**: no new third-party dependencies.
- **Data**: new persistent transaction storage; existing data untouched; migration is additive.
- **Out of scope**: tagging, grouping, automation references, the automation editor, per-account drill-in from dashboard cards, notification service, workflow engine, payment preparation.
