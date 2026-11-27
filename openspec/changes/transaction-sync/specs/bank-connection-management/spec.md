# bank-connection-management Delta

## MODIFIED Requirements

### Requirement: Local-copy accounts

Accounts marked `in_consent = 0` (kept-as-local-copy) SHALL be skipped by the sync runner (they are outside the authorization's account filter — PSD2: BankTeller shows exactly what the authorization returns; local copies are never re-fetched — **their transaction rows are equally frozen**: never re-fetched, never updated, surviving as read-only history exactly as their `balances` rows do). Their presentation uses the existing freshness vocabulary: permanently stale ("Last updated X ago") and the "Local copy" tag — the tag is the connections section's archived-record marker for its dense account rows (which carry no status slot); on the dashboard the archived-record marker is the canonical slot's "Local copy — not synchronized" status (per the `account-overview` capability's local-copy dashboard treatment — greyed, slot status, excluded from the hero total; the bare tag is retired on dashboard cards as redundant beneath the slot line). On the Transactions screen, local-copy accounts are excluded from the default working set (the account picker's "Local copies" group is unchecked by default, per the `transaction-overview` capability's pinned filter deck requirement). The inline delete affordance in the connections section — the only per-account deletion path for ALREADY-KEPT local copies (the missing-accounts dialog's scoped delete covers newly missing accounts at their detection; this affordance is the standing path for kept copies) — SHALL be **confirmed** (user ruling, post-implementation: a one-click irreversible deletion of the account row and its balance history is the same data-loss class as connection removal and violates the intent principle's "an explicit, confirmed act"; a confirmation dialog, mirroring the remove-connection pattern, gates the deletion — the button is the trigger, the dialog is the gate). The confirmation dialog SHALL name the specific account (display name / masked IBAN) and state what is deleted (the kept data: last-known balance, the account's transaction history, and the account record) with honest irreversibility copy; deleting removes the account row, its `balances`, **and its `transactions`** in one transaction (per the `database` capability's local-copy deletion transaction). Keeping a local copy is retention, not deletion — it never triggers the automation guard; the automation guard (disabled-with-generic-reason) applies to the dialog's confirm action when the workflow feature introduces automations.

#### Scenario: Sync runner skips local copies

- **WHEN** a sync run executes for a session with local-copy accounts
- **THEN** only `in_consent = 1` accounts are fetched; local-copy accounts, their balances, AND their transactions are untouched

#### Scenario: Local copies present as permanently stale

- **WHEN** the dashboard or connections section renders a local-copy account
- **THEN** it shows its last-known balance in stale styling with the surface's archived-record marker — the "Local copy" tag in the connections section's dense rows, the "Local copy — not synchronized" status slot on dashboard cards (no bare tag beside it) — never presented as currently synchronized
