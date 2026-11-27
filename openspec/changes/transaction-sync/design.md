# Design

## Context

The balance-sync engine (three triggers, 6-h background interval, per-account outcomes, per-bank rate-limit skip) and the dashboard/account-connection surfaces are implemented; transactions are neither fetched nor stored. Enable Banking API facts (from the authoritative OpenAPI spec, the EB FAQ, the `strategy` changelog, and the official continuation-key sample — gathered in this change's exploration):

- `GET /accounts/{uid}/transactions` — per-account, one HTTP call per page, `continuation_key` pagination (empty pages still paginate; key valid only in the current session; all other GET parameters must stay identical across pages).
- `strategy=longest` (first fetch): ignores `date_to`, never fails `WRONG_TRANSACTIONS_PERIOD`, may use extra ASPSP calls. `strategy=default` + `date_from` for updates — EB's own recommendation for "updating previously fetched transaction feed".
- Full history is available only ~1 hour after consent; later fetches are restricted to ~90 days by many ASPSPs.
- Response ordering is unspecified (varies per ASPSP) — no arrival-order assumptions.
- `entry_reference` is unique+immutable only for booked transactions on same-hash accounts; some ASPSPs send none, some duplicates. Pending (`PDNG`) entries may carry no reference; EB recommends excluding pending from matching when in doubt. `transaction_id` is explicitly unstable — never identity.
- EB documents no post-booking revision and no "expected booked date" field.
- `Access.transactions_extended_history` defaults to true and we never send it → users may see an extra SCA at connection in exchange for full history where the ASPSP supports it. No client change needed.
- Transactions fetches count as generic "data fetches" toward the ~4/day ASPSP background limit (PSU'd calls exempt); no per-payload pricing.

## Goals / Non-Goals

**Goals:** transaction data path end-to-end (client → engine → storage → API → UI) on the existing run/log/outcome/skip structure; a UI that makes the feature detectable and becomes the automation substrate.

**Non-Goals:** tagging, grouping, automation references, the automation editor, per-account drill-in from dashboard cards, notification service, payment preparation, any change to the dashboard surface.

## Decisions

### D1 — Transaction fetch rides the existing runs (no new trigger, no separate engine)

Transactions are fetched per account *within* the existing sync runs, right after the balance fetch, sharing the run's PSU context, session-status refresh, rate-limit skip, and `sync_log` entry. Per-account transaction outcomes extend the existing outcome rows. Alternative (separate transaction engine on its own schedule) rejected: it doubles the run structure and the 4/day budget is shared per ASPSP anyway — one run per session per trigger stays within the accounting the rate-limit skip already manages.

### D2 — Initial import: `strategy=longest`, PSU'd, inside the wizard step

The ~1-hour full-history window makes the wizard's import step the only possible home: immediate, user-present, and already engine-scoped and server-completed. The hoover may consume extra ASPSP calls — acceptable because PSU'd calls bypass the background budget. Ongoing runs use `strategy=default` with a per-account `booking_date` watermark, stored as a nullable per-account column (null = the next fetch uses the default lookback of 90 days, the regulatory availability horizon for accounts without a hoover), advancing only on successful transaction fetches.

### D3 — One table, status column discriminator; pending as unkeyed overlay

Booked and pending rows live in one `transactions` table; the status column discriminates. Booked identity = `(identification_hash, entry_reference)` with a fallback for NULL/duplicate references: a content-hash family (normalized amount, currency, direction indicator, booking date, counterparty name, remittance hash) scoped within a fetch window — collision-tolerant (duplicates resolve as first-match, consistent with the merge cascade's multi-row tolerance). Pending rows carry no cross-fetch identity: they are reconciled per account per fetch (update-in-place by best match within the account's open pending set, removed only on booked arrival or absence across two consecutive runs per the normative removal rule, replaced on booked arrival). Alternatives (separate pending table, or entry_reference-keyed pending) rejected: pending identity is unreliable per EB's own docs; per-account reconciliation is the honest model.

### D4 — Promotion recorded on the row by sync-time comparison; no history table

The booked arrival checks the account's pending set for a plausible match (amount within tolerance? counterparty? date proximity — concretely resolved against sandbox data at implementation); a match replaces the pending row and records `PDNG → BOOK` as a state change on the row (with the previous amount where it differed). This is everything the future automation trigger needs ("transaction was promoted" — user ruling from exploration) without a state-history table. Accepted assumption (EB documents nothing): booked rows do not revise after booking; if a bank ever revises one, the upsert updates it silently and the state change records the field diff — no spec change needed.

### D5 — Transactions API: keyset-style window cursor, server-side filtering

`GET /api/transactions` pages by `(booking_date, id)` cursor (stable under inserts, unlike offset paging — matches the infinite-scroll client). Filters: accounts, date range, status, free-text search (`LIKE`-based across the stored text fields — no FTS index; a single-user SQLite workload with thousands of rows needs no more, and the additive contract is a parameter question, not an engine question). Amount search parses to a numeric compare. The response embeds account/bank discriminators and the local-copy flag per row, so the SPA needs no second fetch — the same one-payload pattern as `GET /api/accounts`.

### D6 — The UI follows the designer's proposal with the user's ratified refinements

Eight new design-language patterns (full statement of each in the "Design language additions" section below — they land as DESIGN-LANGUAGE.md edits in tasks): (1) debit color invariant (emerald credits, plain debits, never danger); (2) pinned filter deck + crop-signal hairline; (3) pending badge vocabulary; (4) end-of-stream stamp; (5) running-balance computability boundary (booked-only, contiguous-from-now only, suppressed under search/closed ranges unless `balance_after_transaction` anchors, hoover-boundary cutoff); (6) local-copy handling in projections (picker group unchecked by default, no separate toggle — the picker IS the mechanism; mixed-set info glyph with persistent tooltip naming the included frozen amounts; pure-local views render `onSurfaceVariant`); (7) in-list upcoming horizon divider (permanent, re-labeling from the future side); (8) bidirectional Today pill. Running balance is computed client-side (the windowed contract guarantees contiguity; no new endpoint); booked-only projection; per-currency stacked decimal-aligned figures.

Wording consistency (user ruling): the project's established term is **"Local copy"** / "kept-as-local-copy" — the Transactions screen uses exactly this term (picker group name, row tag, tooltip copy), never "archived accounts".

### D7 — Foreign keys are already enforced; this change builds on them

The main database spec already carries the FK-enforcement requirements (per-connection `foreign_keys=true`, ownership cascades, the session-to-account tripwire) and `DatabaseFactory` already enables them — the `enable-db-foreign-keys` change landed and was archived before this proposal. The transactions table therefore designs against enforced constraints from birth: the account edge is the ownership edge (cascade), the sync-run reference is a nullable historical-metadata edge (`ON DELETE SET NULL` — see the database delta; the merge's sync-log deletion must neither fail nor cascade surviving transactions).

### D8 — Sign/indicator reconciliation resolved empirically

EB does not document whether `DBIT` amounts carry a negative sign. The client preserves both fields verbatim; the persistence layer derives the display sign from `credit_debit_indicator` (CRDT = `+`, DBIT = `-`) and treats the amount string's sign as a cross-check to resolve against sandbox data during implementation — one test pins the observed convention.

## Design language additions

(ratified in exploration; each becomes a DESIGN-LANGUAGE.md section or component spec — see D6 and tasks)

1. **Transaction debit color invariant** — debits: standard text + explicit `-`, never danger; credits: `emerald` + explicit `+`.
2. **Pinned filter deck** — filters pinned beneath the top bar on dense data-stream screens; `CropSignaledScroll` hairline at the deck boundary.
3. **Pending badge vocabulary** — brass pill (12% wash, clock glyph, bronze text), italic/muted amount; provisional, never alarmist.
4. **End-of-stream ledger stamp** — quiet mono terminal row with verified total count.
5. **Running-balance computability boundary** — backward projection only on a contiguous-from-now timeline; suppression rules as specced in `transaction-overview`.
6. **Local-copy projection handling** — picker-group mechanism, mixed-set info glyph, `onSurfaceVariant` frozen figures; term "Local copy" everywhere.
7. **Upcoming horizon divider** — in-list, permanent, dashed-border brass row separating fact from forecast, re-labeling by viewing direction.
8. **Jump-to-Today pill** — bidirectional floating anchor, arrow oriented toward today.

## Risks / Trade-offs

- [Pending rows are inherently unstable (amounts change, entries cancelled, no reliable identity)] → the overlay model accepts ephemerality by design; removal is conservative and normative in the deltas: a pending row is removed only on booked arrival or after absence across **two consecutive** sync runs — a single missed fetch never deletes (a transient API gap must not delete a row a later fetch still returns).
- [Multi-candidate pending→booked matches and NULL/duplicate-reference collisions are decided at implementation] → spec-level precedence: first-match on the scoped, deterministically ordered candidate set (amount-then-date-then-counterparty ordering within the account's window — the same multi-row tolerance the merge cascade uses); numeric tolerances are pinned empirically by the sandbox tests (D4/D8, the established pinning-test precedent).
- [ASPSPs with NULL/duplicate `entry_reference` may duplicate rows across runs] → content-hash fallback family with window scoping; dedup quality depends on payload richness; worst case is duplicate rows visible in the list (annoying, not data-corrupting) — acceptable for the pre-production stage; revisit with real-bank data.
- [Transaction fetches consume the shared ~4/day background budget] → fetches ride the existing 6-h cadence and the rate-limit skip; no additional per-run fetches beyond one transactions call per account (plus pages during the same run).
- [Closed date ranges break the running-balance projection] → suppressed per the computability boundary (pattern 5) unless a bank anchor exists; the UI never renders an uncomputable figure.
- [Large initial imports (many pages) may hold a run open long] → the hoover is engine-scoped and backgroundable by design (wizard step completes independently); the run's per-account outcome records completion.

## Migration Plan

One additive migration (new tables/columns); no existing data touched; version-inference ladder extends per the established pattern. Rollback-safe: all new columns nullable/defaulted; existing queries untouched.

## Open Questions

- The exact pending→booked match heuristics (amount tolerance, date proximity window) are resolved against sandbox data during implementation (D4) — a test pins the convention once observed.
- The concrete content-hash normalization recipe for NULL-reference fallback (D3) is finalized in code review with sandbox fixtures; the spec-level contract (no duplicates for stable references, no invented references) is fixed.
