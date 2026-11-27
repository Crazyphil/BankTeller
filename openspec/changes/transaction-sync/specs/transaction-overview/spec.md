# transaction-overview

## ADDED Requirements

### Requirement: Transactions screen shell and tab integration

The SPA SHALL add a Transactions screen as a top-level tab destination (per the `app-navigation` capability's "Transactions tab entry" requirement), rendered inside `ScreenShell` with `BrandedTopBar` unchanged. The screen SHALL compose: a header zone (title "Transactions", a metadata line — total matching count and the global sync freshness, styled per the dashboard's metadata strip conventions), a pinned filter deck, and an independently scrollable transaction list in `CropSignaledScroll` with the `LedgerScrollbar` (crop hairlines at the deck boundary above and the tab bar boundary below). The screen reads its data from `GET /api/transactions` (per the `transaction-history` capability) and SHALL NOT call Enable Banking from the frontend.

#### Scenario: Screen composition

- **WHEN** the user opens the Transactions tab
- **THEN** the header, pinned filter deck, and scrollable list render inside the shell with the bottom tab bar indicating the Transactions selection

### Requirement: Pinned filter deck

The filter deck SHALL pin above the list and provide, now: a full-text search field (counterparty, remittance, IBAN, amount — leading `Search` icon, trailing clear affordance), an account picker, a date-range control, and a status filter (`All` | `Booked` | `Pending`), plus an active-filter pill strip with a "Clear all" Inline Text XS control. The account picker SHALL group accounts under their bank (deterministic bank and account ordering per the bank-connection-management ordering contract) and SHALL include a "Local copies" group for kept-as-local-copy accounts — **unchecked by default** (per the `transaction-history` capability's local-copy transaction freeze requirement; there is deliberately NO separate "include local copies" toggle: the picker's group check is the single mechanism, individual checks work everywhere). Future filters (tags, automation references) SHALL slot into the deck's facet row without restructuring it. On mobile (<480dp) the facet chips wrap into a horizontally scrollable row and filter selection opens a bottom sheet with 48dp touch targets.

#### Scenario: Account picker with Local copies group

- **WHEN** the user opens the account picker
- **THEN** accounts are grouped by bank with a trailing "Local copies" group whose entries are unchecked; checking the group's header selects all its accounts, and the transactions list includes those accounts' frozen rows

### Requirement: Today-anchored timeline

The transaction list SHALL be a timeline anchored at TODAY on tab open: booked history renders below (reverse-chronological by `booking_date`), and the provisional future zone renders ABOVE today — future-dated entries (pending with a future `booking_date`, scheduled entries) in their dated sections, and **undated pending entries at the absolute top** (signaling "some time ahead"). Past-dated pending entries sort chronologically like any past transaction, badged, with no special casing. Date section headers render date labels (Today/Yesterday/absolute date) and are sticky beneath the filter deck.

#### Scenario: Default anchor and future discovery

- **WHEN** the user opens the tab and future-zone entries exist
- **THEN** the list is anchored at today with the upcoming horizon divider visible above today, and scrolling up reveals the future zone

### Requirement: Upcoming horizon divider

The boundary between the future zone and settled history SHALL be an in-list divider row above today (36dp, 12% brass wash, dashed hairline borders, bronze text): "N upcoming transactions · provisional" with a trailing "View" jump affordance (Inline Text XS, omitted on mobile — the whole row is the touch target). Tapping the row scrolls smoothly into the future zone. The divider is a permanent list item — it scrolls with the timeline, never collapses, and re-labels when viewed from the future side ("Present timeline begins below") so it always names the direction it points.

#### Scenario: Divider re-labels by viewing direction

- **WHEN** the user scrolls up into the future zone and looks back down at the divider
- **THEN** the divider reads "Present timeline begins below" with a downward affordance, and tapping it scrolls smoothly back toward today


### Requirement: Running balance in section headers

Date section headers SHALL carry a running balance: the projected balance at the end of that header's day, computed client-side by backward projection (current balance minus booked transactions after that day, per currency, stacked and decimal-aligned per the dashboard hero's mixed-currency convention — never combined across currencies). The projection SHALL be active only when the loaded timeline is temporally contiguous from now (unfiltered or open-ended date presets) and the working set excludes local-copy accounts by default. It SHALL be suppressed under active search, under closed historical date ranges, and below the hoover boundary (the earliest synced transaction) — headers render date-only in those cases. Where the bank provided `balance_after_transaction` on a row, that exact figure anchors the projection for that account at that row (optional enhancement, never a display dependency). Overdrawn balances render with a leading minus in standard text color (debt is an accounting state, not an error).

In the global view the projection spans the selected live accounts; when the working set mixes live and local-copy accounts, the header SHALL carry a quiet info glyph (the hero freshness glyph's metrics) with a persistent tooltip naming the frozen amounts included per currency ("Includes local-copy balances: 1.250,00 EUR") — the glyph is hidden when the working set is live-only (the header then silently agrees with the dashboard hero) and in pure-local-copy views (every figure is frozen and rendered per the archived-record convention). Filtering to a single local-copy account projects from its frozen balance, rendered in `onSurfaceVariant`.

#### Scenario: Backward projection while scrolling

- **WHEN** the user scrolls the unfiltered global list and a day's header reaches the top of the viewport
- **THEN** the header shows the projected end-of-day balance for that day, computed from booked rows only, per currency

#### Scenario: Suppression under search

- **WHEN** a search term is active
- **THEN** section headers render date-only, with no balance figures

#### Scenario: Mixed working set divergence indicator

- **WHEN** the account selection mixes live and local-copy accounts
- **THEN** the running balance carries the info glyph whose tooltip names the included local-copy amounts per currency; with a live-only selection the glyph is absent

### Requirement: Transaction list item

Each row SHALL be a dense two-line ledger item: a 32dp visual anchor (direction indicator: emerald-washed downward arrow for credits, plain surface upward arrow for debits, dashed-outline clock for pending), the headline (counterparty name with the graceful fallback chain: name → masked IBAN → first remittance line → transaction code/purpose → literal "Transaction"), and the metadata subline (`remittance excerpt · account name · time`, segments omitting cleanly when absent). The amount renders right-aligned in JetBrains Mono tabular figures, decimal-aligned, with ISO currency code suffix: **credits in `emerald` with explicit `+`, debits in standard `onSurface` with explicit `-`, NEVER danger red** (routine spending is not an error). Healthy booked rows render UNMARKED (no badge — the healthy state is the absence of decoration); pending rows carry the brass "Pending" pill (clock glyph, bronze text on 12% brass wash, italic/muted amount); local-copy rows carry the "Local copy" tag with `onSurfaceVariant` figures. Amounts NEVER animate (no count-up/shimmer, per the design language's motion rules); a sync updating a pending row's amount updates the figure statically. Tapping a row expands an in-place read-only detail drawer (200ms): the full remittance array line-by-line, all present dates (booking/transaction/value), bank and account identity, masked IBAN, and the bank reference — with a copy affordance. No per-row mutating actions exist (transaction identity is weak). Future slots (tags, automation references) are reserved in the row layout without being built.

#### Scenario: Pending row vs booked row

- **WHEN** a pending and a booked transaction render adjacently
- **THEN** the pending row carries the brass pill and muted italic amount, the booked row carries no badge, and both amounts are decimal-aligned with the booked figure in standard/credit color

#### Scenario: Amounts never animate

- **WHEN** a sync changes a pending transaction's amount while the list is visible
- **THEN** the figure updates statically with no count-up, shimmer, or slide

### Requirement: Scroll affordances and paging UX

The list SHALL page via windowed cursor fetches triggered by infinite scroll (prefetching within ~5 rows of the loaded end), with a fixed-height quiet inline loader ("Loading earlier transactions…") while a window is in flight and zero layout bounce on its mount/dismount. When the cursor is exhausted, the list terminates with the end-of-stream ledger stamp (mono, quiet, with the verified total count). A floating "Today" pill (32dp, centered above the tab bar) SHALL appear when scrolled more than ~1.5 viewports from the today anchor, with its arrow oriented toward today (up from the past, down from the future); tapping returns smoothly to today. A promotion observed mid-view SHALL NOT re-sort rows under the cursor — reconciliation lands on the next refresh or tab revisit.

#### Scenario: Infinite scroll fetches windows

- **WHEN** the user scrolls near the end of the loaded rows
- **THEN** the next window is fetched and appended with the inline loader visible meanwhile, until the stamp renders at the end

### Requirement: Transactions state matrix

The screen SHALL specify presentations for: (1) **no banks connected** — a quiet info box with a direct "Connect a bank" action (the dashboard empty-state trigger); (2) **initial import in flight** — a centered waiting state ("Importing your transaction history…"), tab bar functional; (3) **no filter results** — a quiet panel echoing the query with a "Reset filters" action; (4) **healthy stream** — the timeline; (5) **per-bank degradation** — the affected bank's cached rows remain visible and a per-bank notice renders above the list (transient/rate-limited in brass naming the refresh or next automatic sync, consent-dead/expired in danger naming re-authorization, per the `sync-error-presentation` capability's vocabulary and copy rules — one bank's failure never smears across the list); (6) **local-copy rows** — frozen, badged, `onSurfaceVariant` figures, never a degradation; (7) **pending entries** — provisional styling per the future zone; (8) **in-flight sync** — stale-while-revalidate: rows stay readable and the metadata line shows the quiet updating indicator, no screen flash.

#### Scenario: Per-bank failure stays localized

- **WHEN** one bank's transaction fetch failed while others are fresh
- **THEN** the fresh banks' rows render normally, the failed bank's cached rows remain visible, and a single brass notice names that bank and its remedy
