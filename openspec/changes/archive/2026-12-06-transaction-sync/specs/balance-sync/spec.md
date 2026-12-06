# balance-sync Delta

## ADDED Requirements

### Requirement: Transaction fetching in sync runs

Every sync run (login, manual, background, and the wizard's initial import with its `strategy=longest` carve-out per the `transaction-history` capability's "Initial transaction import at connection time" requirement) SHALL, for each fetchable account, fetch transactions in addition to balances: `strategy=default`, a `date_from` watermark on the account's stored transaction watermark (a nullable per-account `booking_date` watermark per the `database` capability's transactions-tables requirement — null means the account's next fetch uses a default lookback window of 90 days, the regulatory availability horizon for accounts without a hoover), following all continuation pages. The watermark advances only on the account's successful transaction fetch — to the latest successfully fetched `booking_date`, computed over non-pending rows only (a pending entry never moves it) and capped at today (UTC): a future-dated booked/scheduled entry must never become `date_from`, which Enable Banking rejects with `DATE_FROM_IN_FUTURE` — failing the account's fetch on every subsequent run until the calendar passes it (review finding B3, post-implementation). Response ordering is unspecified by Enable Banking — the engine SHALL sort locally and never rely on arrival order for watermark or dedup decisions.

A failure of the transaction fetch SHALL NOT fail the account's balance fetch or the run's balance outcome: the per-account outcome storage gains the transaction fetch's outcome as a second, independent row (fetch-kind discriminator per the `database` capability's transactions-tables requirement — status, error bin, error code, message, fetch timestamp), recorded independently of the balance outcome for the same account and run. The per-account sync-outcomes vocabulary, the sync log's classification rules, and the per-bank rate-limit skip apply to transaction fetches unchanged: a transaction-fetch `ASPSP_RATE_LIMIT_EXCEEDED` arms/skips per the existing per-bank rules, and `EXPIRED_SESSION` et al. propagate to the transaction outcome exactly as to the balance outcome.

The run's `sync_log` classification under mixed outcomes: a run SHALL be recorded `success` only when all fetchable accounts succeeded at BOTH fetch kinds; a rate-limited transaction fetch (with balance success) records the run `rate_limited` (arming the per-bank skip — the skip's semantics are per-session, not per-fetch-class: the next user-triggered run skips the session entirely, which is the honest behavior when either fetch class burned the budget); a consent-dead transaction fetch propagates per the existing error rules. The remove-during-sync race guard extends to transaction writes: before upserting a transaction or updating a pending row, the runner confirms the account row (and its session) still exists; a guarded no-op does not fail the run.

Booked rows are upserted per the `database` capability's transaction identity and deduplication requirement. A booked row replacing the account's matching pending row records the promotion (status change `PDNG` → `BOOK`) — the state change is recorded on the row by sync-time comparison, with no separate state-history table (Enable Banking documents no post-booking revision; accepted assumption recorded in this change's design.md). Pending rows follow the `transaction-history` capability's pending-transaction-overlay removal rule (booked arrival or absence across two consecutive runs — never a single missed fetch). No row's mutable fields are updated with animation- or event-emitting side effects beyond the state change recording (the future automation engine consumes state changes; this change only records them).

#### Scenario: Transaction fetch fails independently of the balance fetch

- **WHEN** an account's balance fetch succeeds but its transaction fetch fails transiently in the same run
- **THEN** the balance outcome is recorded `success`, the transaction outcome is recorded `error` with its error bin, and both are visible as the account's latest outcomes

#### Scenario: Watermark advances only on success

- **WHEN** an account's transaction fetch fails or is rate-limited
- **THEN** the account's watermark is unchanged and the next successful run re-fetches from the same watermark
